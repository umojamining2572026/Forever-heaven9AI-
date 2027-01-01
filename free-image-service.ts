export interface FreeImageResult {
  imageBase64: string;
  mimeType: string;
  provider: "cloudflare_workers_ai_free" | "huggingface_free" | "openverse_free_web_photo";
  model: string;
  isGenerated: boolean;
  caption: string;
  license?: string;
  creator?: string;
  sourceUrl?: string;
}

export interface FreeImageProviderStatus {
  cloudflareConfigured: boolean;
  huggingFaceConfigured: boolean;
  openverseFallbackEnabled: boolean;
  paidGeminiImageAllowed: boolean;
}

const MAX_IMAGE_BYTES = 8 * 1024 * 1024;
const DEFAULT_TIMEOUT_MS = 25_000;
const OPENVERSE_TIMEOUT_MS = 12_000;

export function getFreeImageProviderStatus(): FreeImageProviderStatus {
  return {
    cloudflareConfigured: Boolean(
      (process.env.CF_ACCOUNT_ID || "").trim() && (process.env.CF_API_TOKEN || "").trim()
    ),
    huggingFaceConfigured: Boolean((process.env.HF_TOKEN || "").trim()),
    openverseFallbackEnabled: true,
    paidGeminiImageAllowed:
      String(process.env.ALLOW_PAID_GEMINI_IMAGE || "").trim().toLowerCase() === "true",
  };
}

function resolveDimensions(aspectRatio: string): { width: number; height: number } {
  const ratio = String(aspectRatio || "1:1").trim();
  if (ratio === "16:9") return { width: 1024, height: 576 };
  if (ratio === "9:16") return { width: 576, height: 1024 };
  if (ratio === "4:3") return { width: 896, height: 672 };
  if (ratio === "3:4") return { width: 672, height: 896 };
  return { width: 768, height: 768 };
}

function detectMimeType(bytes: Buffer, contentTypeHeader: string): string {
  const header = contentTypeHeader.split(";")[0].trim().toLowerCase();
  if (header === "image/png" || header === "image/jpeg" || header === "image/webp") {
    return header;
  }
  if (bytes.length >= 4 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) {
    return "image/png";
  }
  if (bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
    return "image/jpeg";
  }
  if (bytes.length >= 12 && bytes.subarray(0, 4).toString("ascii") === "RIFF" && bytes.subarray(8, 12).toString("ascii") === "WEBP") {
    return "image/webp";
  }
  return "image/jpeg";
}

function isSafeHttpsUrl(raw: string): boolean {
  try {
    const parsed = new URL(raw);
    if (parsed.protocol !== "https:") return false;
    const host = parsed.hostname.toLowerCase();
    if (
      host === "localhost" ||
      host === "127.0.0.1" ||
      host === "::1" ||
      host.endsWith(".local") ||
      host.endsWith(".internal") ||
      /^10\./.test(host) ||
      /^192\.168\./.test(host) ||
      /^172\.(1[6-9]|2\d|3[01])\./.test(host) ||
      /^169\.254\./.test(host)
    ) {
      return false;
    }
    return true;
  } catch {
    return false;
  }
}

async function fetchWithTimeout(url: string, init: RequestInit, timeoutMs: number): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

async function generateWithCloudflareFree(
  prompt: string,
  aspectRatio: string
): Promise<FreeImageResult> {
  const accountId = (process.env.CF_ACCOUNT_ID || "").trim();
  const apiToken = (process.env.CF_API_TOKEN || "").trim();
  if (!accountId || !apiToken) {
    throw new Error("Cloudflare Workers AI free tier not configured.");
  }
  const model = (process.env.CF_IMAGE_MODEL || "@cf/black-forest-labs/flux-1-schnell").trim();
  const { width, height } = resolveDimensions(aspectRatio);
  const endpoint = `https://api.cloudflare.com/client/v4/accounts/${encodeURIComponent(accountId)}/ai/run/${model}`;

  const res = await fetchWithTimeout(
    endpoint,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${apiToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ prompt: prompt.slice(0, 1000), num_steps: 4, width, height }),
    },
    DEFAULT_TIMEOUT_MS
  );

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`Cloudflare Workers AI HTTP ${res.status}: ${errText.slice(0, 180)}`);
  }

  const ct = String(res.headers.get("content-type") || "");
  if (ct.includes("application/json")) {
    const json: any = await res.json();
    const b64 = String(json?.result?.image || json?.image || "").replace(/^data:[^;]+;base64,/, "").trim();
    if (!b64) throw new Error("Cloudflare Workers AI did not return image bytes.");
    const bytes = Buffer.from(b64, "base64");
    return {
      imageBase64: b64,
      mimeType: detectMimeType(bytes, "image/jpeg"),
      provider: "cloudflare_workers_ai_free",
      model,
      isGenerated: true,
      caption: `Ifoto yakozwe ku buntu biciye kuri Cloudflare Workers AI (${aspectRatio}).`,
    };
  }

  const bytes = Buffer.from(await res.arrayBuffer());
  if (bytes.length === 0 || bytes.length > MAX_IMAGE_BYTES) {
    throw new Error("Cloudflare Workers AI returned invalid image size.");
  }
  return {
    imageBase64: bytes.toString("base64"),
    mimeType: detectMimeType(bytes, ct),
    provider: "cloudflare_workers_ai_free",
    model,
    isGenerated: true,
    caption: `Ifoto yakozwe ku buntu biciye kuri Cloudflare Workers AI (${aspectRatio}).`,
  };
}

async function generateWithHuggingFaceFree(
  prompt: string,
  aspectRatio: string
): Promise<FreeImageResult> {
  const token = (process.env.HF_TOKEN || "").trim();
  if (!token) {
    throw new Error("Hugging Face free tier token not configured.");
  }
  const model = (process.env.HF_IMAGE_MODEL || "black-forest-labs/FLUX.1-schnell").trim();
  const { width, height } = resolveDimensions(aspectRatio);
  const endpoint = `https://router.huggingface.co/hf-inference/models/${model}`;

  const res = await fetchWithTimeout(
    endpoint,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
        Accept: "image/jpeg,image/png",
      },
      body: JSON.stringify({
        inputs: prompt.slice(0, 1000),
        parameters: { width, height },
      }),
    },
    DEFAULT_TIMEOUT_MS
  );

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    throw new Error(`Hugging Face HTTP ${res.status}: ${errText.slice(0, 180)}`);
  }

  const ct = String(res.headers.get("content-type") || "");
  if (!ct.toLowerCase().startsWith("image/")) {
    throw new Error(`Hugging Face returned non-image response (${ct || "unknown"}).`);
  }
  const bytes = Buffer.from(await res.arrayBuffer());
  if (bytes.length === 0 || bytes.length > MAX_IMAGE_BYTES) {
    throw new Error("Hugging Face returned invalid image size.");
  }
  return {
    imageBase64: bytes.toString("base64"),
    mimeType: detectMimeType(bytes, ct),
    provider: "huggingface_free",
    model,
    isGenerated: true,
    caption: `Ifoto yakozwe ku buntu biciye kuri Hugging Face (${aspectRatio}).`,
  };
}

function buildSearchQuery(prompt: string): string {
  const cleaned = prompt
    .replace(/aspect ratio[:\s]*[0-9:]+/gi, " ")
    .replace(/style[:\s]*[^.,;]+/gi, " ")
    .replace(/no text overlays?/gi, " ")
    .replace(/[^a-zA-Z0-9\s'-]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  const words = cleaned.split(" ").filter((w) => w.length >= 2).slice(0, 6);
  return words.join(" ") || "futuristic blue technology";
}

async function searchFreeOpenversePhoto(prompt: string): Promise<FreeImageResult> {
  const query = buildSearchQuery(prompt);
  const apiUrl = `https://api.openverse.org/v1/images/?q=${encodeURIComponent(query)}&page_size=6&mature=false`;

  const searchRes = await fetchWithTimeout(
    apiUrl,
    {
      method: "GET",
      headers: {
        "User-Agent": "DOLPHIN-AI-10/1.0 (Android; free-photo-search)",
        Accept: "application/json",
      },
    },
    OPENVERSE_TIMEOUT_MS
  );

  if (!searchRes.ok) {
    throw new Error(`Openverse HTTP ${searchRes.status}`);
  }

  const payload: any = await searchRes.json();
  const results: any[] = Array.isArray(payload?.results) ? payload.results : [];
  for (const item of results) {
    const candidateUrl = String(item?.url || item?.thumbnail || "").trim();
    if (!candidateUrl || !isSafeHttpsUrl(candidateUrl)) continue;
    try {
      const imgRes = await fetchWithTimeout(
        candidateUrl,
        {
          method: "GET",
          headers: {
            "User-Agent": "DOLPHIN-AI-10/1.0 (Android; free-photo-search)",
            Accept: "image/jpeg,image/png,image/webp,image/*",
          },
        },
        OPENVERSE_TIMEOUT_MS
      );
      if (!imgRes.ok) continue;
      const ct = String(imgRes.headers.get("content-type") || "");
      if (!ct.toLowerCase().startsWith("image/")) continue;
      const bytes = Buffer.from(await imgRes.arrayBuffer());
      if (bytes.length < 1024 || bytes.length > MAX_IMAGE_BYTES) continue;

      const title = String(item?.title || query).trim().slice(0, 90);
      const creator = String(item?.creator || "Unknown").trim().slice(0, 60);
      const license = String(item?.license || "CC").trim().toUpperCase();
      const sourceUrl = String(item?.foreign_landing_url || candidateUrl).trim();

      return {
        imageBase64: bytes.toString("base64"),
        mimeType: detectMimeType(bytes, ct),
        provider: "openverse_free_web_photo",
        model: "openverse-public-cc",
        isGenerated: false,
        title,
        creator,
        license,
        sourceUrl,
        caption: `Ifoto y’ubuntu yatoranijwe kuri internet (${title} — ${license}, ntiyakozwe na AI). Kugira AI ikore amafoto mashasha ku buntu, shyira CF_ACCOUNT_ID+CF_API_TOKEN canke HF_TOKEN kuri Render.`,
      } as FreeImageResult;
    } catch {
      continue;
    }
  }
  throw new Error(`No downloadable free photo found on Openverse for "${query}".`);
}

/**
 * Attempts free image generation providers first (Cloudflare Workers AI Free, then Hugging Face Free).
 * If none are configured or they fail, optionally falls back to Openverse public CC photo search
 * (always honestly flagged with isGenerated: false).
 */
export async function resolveFreeImage(
  prompt: string,
  aspectRatio: string,
  allowWebPhotoFallback = true
): Promise<{ result: FreeImageResult; errors: string[] }> {
  const errors: string[] = [];
  const status = getFreeImageProviderStatus();

  if (status.cloudflareConfigured) {
    try {
      return { result: await generateWithCloudflareFree(prompt, aspectRatio), errors };
    } catch (err: any) {
      errors.push(`cloudflare: ${err?.message || err}`);
    }
  }

  if (status.huggingFaceConfigured) {
    try {
      return { result: await generateWithHuggingFaceFree(prompt, aspectRatio), errors };
    } catch (err: any) {
      errors.push(`huggingface: ${err?.message || err}`);
    }
  }

  if (allowWebPhotoFallback) {
    try {
      return { result: await searchFreeOpenversePhoto(prompt), errors };
    } catch (err: any) {
      errors.push(`openverse: ${err?.message || err}`);
    }
  }

  throw new Error(
    errors.length > 0
      ? `Free image providers failed: ${errors.join(" | ")}`
      : "No free image provider available."
  );
}
