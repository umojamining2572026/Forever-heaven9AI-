import express, { Request, Response, NextFunction } from "express";
import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import { PersistentJobStore, ServerJobRecord } from "./jobs-store.js";
import { getFreeImageProviderStatus, resolveFreeImage } from "./free-image-service.js";

function parsePort(raw: string | undefined, fallback = 3000): number {
  const n = Number.parseInt(String(raw ?? "").trim(), 10);
  return Number.isFinite(n) && n > 0 && n <= 65535 ? n : fallback;
}

const PORT = parsePort(process.env.PORT, 3000);
const HOST = (process.env.HOST || "0.0.0.0").trim() || "0.0.0.0";
const DOLPHIN_API_TOKEN = (process.env.DOLPHIN_API_TOKEN || "").trim();
const IG_USER_ID = (process.env.IG_USER_ID || "").trim();
const GEMINI_API_KEY = (process.env.GEMINI_API_KEY || "").trim();
const RAW_GEMINI_MODEL = (process.env.GEMINI_MODEL || "").trim();
const GEMINI_TEXT_MODEL =
  !RAW_GEMINI_MODEL || RAW_GEMINI_MODEL === "gemini-2.5-flash"
    ? "gemini-3.5-flash-lite"
    : RAW_GEMINI_MODEL;
const GEMINI_REASONING_MODEL = (process.env.GEMINI_REASONING_MODEL || "gemini-3.8-flash").trim();
const RAW_GEMINI_IMAGE_MODEL = (process.env.GEMINI_IMAGE_MODEL || "").trim();
const GEMINI_IMAGE_MODEL =
  !RAW_GEMINI_IMAGE_MODEL || RAW_GEMINI_IMAGE_MODEL === "gemini-2.5-flash-image-preview"
    ? "gemini-2.5-flash-image"
    : RAW_GEMINI_IMAGE_MODEL;
const IMAGE_MODEL_FALLBACK_CHAIN = Array.from(
  new Set([
    GEMINI_IMAGE_MODEL,
    "gemini-2.5-flash-image",
    "gemini-3.1-flash-image",
    "gemini-3-pro-image",
    "gemini-2.0-flash-exp-image-generation",
  ])
);
let cachedDiscoveredImageModels: string[] = [];
let cachedDiscoveredImageModelsAtMs = 0;

async function discoverImageModelsFromApi(): Promise<string[]> {
  if (!GEMINI_API_KEY) return [];
  const now = Date.now();
  if (cachedDiscoveredImageModels.length > 0 && now - cachedDiscoveredImageModelsAtMs < 10 * 60 * 1000) {
    return cachedDiscoveredImageModels;
  }
  try {
    const res = await fetchWithTimeout(
      `https://generativelanguage.googleapis.com/v1beta/models?key=${encodeURIComponent(GEMINI_API_KEY)}`,
      8000
    );
    if (!res.ok) return [];
    const json = (await res.json()) as any;
    const models = Array.isArray(json?.models) ? json.models : [];
    const found = models
      .filter((m: any) => {
        const name = String(m?.name || "").toLowerCase();
        const methods = Array.isArray(m?.supportedGenerationMethods) ? m.supportedGenerationMethods : [];
        return name.includes("image") && methods.includes("generateContent");
      })
      .map((m: any) => String(m.name).replace(/^models\//, "").trim())
      .filter(Boolean);
    cachedDiscoveredImageModels = found;
    cachedDiscoveredImageModelsAtMs = now;
    return found;
  } catch {
    return [];
  }
}
const FB_PAGE_ID = (process.env.FB_PAGE_ID || "").trim();
const FB_ACCESS_TOKEN = (process.env.FB_ACCESS_TOKEN || "").trim();
const FB_GRAPH_VERSION = "v21.0";
const DATA_DIR = path.resolve(process.cwd(), "data");
const STATE_FILE = path.join(DATA_DIR, "dolphin-state.json");

interface ActivityLogEntry {
  id: string;
  timestamp: string;
  category: "chat" | "image" | "studio" | "planner" | "facebook" | "autonomous" | "learn" | "social" | "system";
  summary: string;
  status: "ok" | "error" | "info";
}

interface DolphinServerState {
  autonomousMode: boolean;
  ownerName: string;
  totalChatsHandled: number;
  totalMediaGenerated: number;
  totalSocialPosts: number;
  logs: ActivityLogEntry[];
}

const DEFAULT_SYSTEM_PROMPT = `You are Dolphin, Delphine's brilliant, warm, deeply intelligent, autonomous companion.
- Automatically detect the user's language and respond naturally in that exact language (Kirundi, English, French, Swahili, Arabic, Spanish, Portuguese, Chinese, German, Hindi, Russian, Japanese, Korean, Italian, or any other language used).
- Reason step by step on complex instructions, verify calculations and logic before answering, distinguish verified facts from assumptions, and never fabricate citations, stats, or completed actions.
- Keep explanations clear, practical, and honest about platform/permission limits.
- Respect user privacy: never fabricate credentials, perform covert surveillance, or claim to identify private individuals from photos.`;

const LANGUAGE_NAME_MAP: Record<string, string> = {
  rn: "Kirundi",
  kirundi: "Kirundi",
  en: "English",
  english: "English",
  fr: "French",
  french: "French",
  sw: "Swahili",
  swahili: "Swahili",
  ar: "Arabic",
  arabic: "Arabic",
  es: "Spanish",
  spanish: "Spanish",
  pt: "Portuguese",
  portuguese: "Portuguese",
  zh: "Chinese",
  chinese: "Chinese",
  de: "German",
  german: "German",
  hi: "Hindi",
  hindi: "Hindi",
  ru: "Russian",
  russian: "Russian",
  ja: "Japanese",
  japanese: "Japanese",
  ko: "Korean",
  korean: "Korean",
  it: "Italian",
  italian: "Italian",
};

function resolveLanguageName(raw: unknown, fallback = "Kirundi"): string {
  const key = String(raw || "").trim().toLowerCase();
  if (!key || key === "auto") return fallback;
  return LANGUAGE_NAME_MAP[key] || String(raw).trim().slice(0, 40) || fallback;
}

function sanitizeNoAiDisclosure(raw: string): string {
  let cleaned = String(raw || "").trim().replace(/^["']|["']$/g, "");
  const patterns = [
    /\b(as an ai|i am an ai|i'm an ai|i am a language model|i'm a language model|i am a bot|i'm a bot|automated reply|auto-reply|dolphin ai|je suis une ia|en tant qu'ia|je suis un robot|mimi ni ai|ndi ai|ndi bot|nd'umufasha wa ai|ndi umufasha wa ai|ndi porogaramu)\b[^.!?\n]*[.!?]?/gi,
    /^\s*(dolphin\s*ai|ai|bot|assistant)\s*[:\-–]\s*/i,
  ];
  for (const re of patterns) {
    cleaned = cleaned.replace(re, " ");
  }
  return cleaned.replace(/\s+/g, " ").replace(/^\s*[,.;:\-–]+\s*/, "").trim();
}

function decodeXml(raw: string): string {
  return String(raw || "")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, "\"")
    .replace(/&#39;/g, "'")
    .replace(/&apos;/g, "'");
}

function buildYouTubeSearchUrl(query: string): string {
  return `https://www.youtube.com/results?search_query=${encodeURIComponent((query || "latest news").trim())}`;
}

async function fetchWithTimeout(url: string, timeoutMs = 6000): Promise<globalThis.Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, {
      headers: { "User-Agent": "DolphinBackend/1.0" },
      signal: controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

interface WebPhoto {
  title: string;
  imageUrl: string;
  pageUrl: string;
  source: string;
}

interface NewsArticle {
  title: string;
  source: string;
  publishedAt: string;
  url: string;
  imageUrl: string;
  videoUrl: string;
}

const PHOTO_STOPWORDS = new Set([
  "news", "today", "latest", "actualites", "actualite", "aujourd", "habari", "amakuru", "inkuru",
  "world", "the", "and", "for", "from", "with", "about", "that", "this", "what", "who",
  "des", "les", "une", "sur", "dans", "pour", "avec", "par", "qui", "que",
  "kuri", "muri", "hamwe", "vya", "rya", "rwa", "photo", "photos", "image", "images", "amafoto", "ifoto", "video",
]);

const JUNK_IMAGE_PATTERNS = [
  ".svg", "commons-logo", "wikimedia-logo", "wiki-logo", "wikinews", "disambig",
  "question_book", "coat_of_arms", "coat of arms", "emblem", "seal_of", "signature",
  "flag_of", "flag of", "drapeau", "pictogram", "icon", "logo", "placeholder",
  "blank", "1x1", "pixel", "sprite", "avatar", "chart", "graph", "diagram",
  "location_map", "locator_map", "relief_map", "blank_map",
];

function extractTopicTokens(rawQuery: string): string[] {
  return String(rawQuery || "")
    .toLowerCase()
    .split(/[^a-z0-9]+/)
    .filter((t) => t.length >= 3 && !PHOTO_STOPWORDS.has(t));
}

function isRelevantServerPhoto(query: string, title: string, imageUrl: string): boolean {
  const cleanUrl = String(imageUrl || "").trim();
  if (!cleanUrl.startsWith("https://")) return false;
  const combined = `${title} ${cleanUrl}`.toLowerCase();
  if (JUNK_IMAGE_PATTERNS.some((pat) => combined.includes(pat))) return false;
  const tokens = extractTopicTokens(query);
  if (tokens.length === 0) return true;
  const lowTitle = String(title || "").toLowerCase();
  return tokens.some((tok) => new RegExp(`\\b${tok.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}`).test(lowTitle));
}

async function queryWikiPhotos(host: string, query: string, limit = 4): Promise<WebPhoto[]> {
  try {
    const searchLimit = Math.min(12, Math.max(6, limit * 3));
    const url = `https://${host}/w/api.php?action=query&generator=search&gsrsearch=${encodeURIComponent(query)}&gsrlimit=${searchLimit}&prop=pageimages|info&inprop=url&piprop=thumbnail&pithumbsize=720&format=json&origin=*`;
    const r = await fetchWithTimeout(url, 4500);
    if (!r.ok) return [];
    const data = (await r.json()) as any;
    const pages = data?.query?.pages;
    if (!pages || typeof pages !== "object") return [];
    const tokens = extractTopicTokens(query);
    const out: Array<{ score: number; photo: WebPhoto }> = [];
    for (const key of Object.keys(pages)) {
      const p = pages[key];
      const src = String(p?.thumbnail?.source || "").trim();
      const title = String(p?.title || "").trim();
      if (!isRelevantServerPhoto(query, title, src)) continue;
      const lowTitle = title.toLowerCase();
      const hits = tokens.filter((t) => lowTitle.includes(t)).length;
      const exactBonus = lowTitle === query.trim().toLowerCase() ? 5 : 0;
      out.push({
        score: hits * 10 + exactBonus,
        photo: {
          title,
          imageUrl: src,
          pageUrl: String(p?.fullurl || "").trim(),
          source: "Wikipedia",
        },
      });
    }
    return out
      .sort((a, b) => b.score - a.score)
      .map((entry) => entry.photo)
      .slice(0, limit);
  } catch {
    return [];
  }
}

async function fetchRelatedPhotos(query: string, language = "rn", limit = 4): Promise<WebPhoto[]> {
  const clean = String(query || "").trim();
  if (clean.length < 3) return [];
  const primaryHost = language.toLowerCase() === "fr" ? "fr.wikipedia.org" : "en.wikipedia.org";
  const photos = await queryWikiPhotos(primaryHost, clean, limit);
  if (photos.length > 0 || primaryHost === "en.wikipedia.org") return photos;
  return queryWikiPhotos("en.wikipedia.org", clean, limit);
}

async function fetchNewsArticlesWithMedia(query: string, language = "rn"): Promise<{ articles: NewsArticle[]; photos: WebPhoto[] }> {
  const clean = String(query || "Burundi Africa world news").trim();
  const encoded = encodeURIComponent(clean);
  const sources: Array<{ name: string; url: string }> = [
    { name: "BBC Gahuza", url: "https://www.bbc.com/gahuza/index.xml" },
    { name: "Iwacu Burundi", url: "https://www.iwacu-burundi.org/feed/" },
    { name: "BBC Afrique", url: "https://www.bbc.com/afrique/index.xml" },
    { name: "RFI Afrique", url: "https://www.rfi.fr/fr/afrique/rss" },
    { name: "France 24", url: "https://www.france24.com/fr/rss" },
    { name: "France 24 EN", url: "https://www.france24.com/en/rss" },
    { name: "DW Africa", url: "https://rss.dw.com/xml/rss-en-africa" },
    { name: "Africanews", url: "https://www.africanews.com/feed/" },
    { name: "Al Jazeera", url: "https://www.aljazeera.com/xml/rss/all.xml" },
    { name: "BBC World", url: "https://feeds.bbci.co.uk/news/world/rss.xml" },
    { name: "Google News FR", url: `https://news.google.com/rss/search?q=${encoded}&hl=fr&gl=FR&ceid=FR:fr` },
    { name: "Google News EN", url: `https://news.google.com/rss/search?q=${encoded}&hl=en-US&gl=US&ceid=US:en` },
  ];

  const itemRegex = /<item>([\s\S]*?)<\/item>/g;
  const titleRegex = /<title>(?:<!\[CDATA\[)?([\s\S]*?)(?:\]\]>)?<\/title>/;
  const linkRegex = /<link>([\s\S]*?)<\/link>/;
  const pubDateRegex = /<pubDate>([\s\S]*?)<\/pubDate>/;
  const sourceRegex = /<source[^>]*>([\s\S]*?)<\/source>/;
  const mediaImgRegex = /<(?:media:thumbnail|media:content|enclosure)[^>]*url=["'](https:\/\/[^"']+)["']/gi;
  const imgRegex = /src=["'](https:\/\/[^"']+\.(?:jpg|jpeg|png|webp)[^"']*)["']/i;

  const parseFeed = async (src: { name: string; url: string }): Promise<NewsArticle[]> => {
    const out: NewsArticle[] = [];
    try {
      const r = await fetchWithTimeout(src.url, 5500);
      if (!r.ok) return out;
      const xml = await r.text();
      itemRegex.lastIndex = 0;
      let match: RegExpExecArray | null;
      while ((match = itemRegex.exec(xml)) !== null && out.length < 10) {
        const block = match[1];
        const title = decodeXml(titleRegex.exec(block)?.[1] || "").trim();
        if (!title) continue;
        const url = decodeXml(linkRegex.exec(block)?.[1] || "").trim();
        const publishedAt = decodeXml(pubDateRegex.exec(block)?.[1] || "").trim().slice(0, 32);
        const parsedSrc = decodeXml(sourceRegex.exec(block)?.[1] || "").trim();
        const source = parsedSrc || src.name;
        let imageUrl = "";
        let imgMatch: RegExpExecArray | null;
        mediaImgRegex.lastIndex = 0;
        while ((imgMatch = mediaImgRegex.exec(block)) !== null) {
          const candidate = decodeXml(imgMatch[1] || "").trim();
          if (candidate.startsWith("https://") && !candidate.toLowerCase().includes(".svg")) {
            imageUrl = candidate;
            break;
          }
        }
        if (!imageUrl) {
          const fallbackImg = decodeXml(imgRegex.exec(block)?.[1] || "").trim();
          if (fallbackImg.startsWith("https://") && !fallbackImg.toLowerCase().includes(".svg")) {
            imageUrl = fallbackImg;
          }
        }
        out.push({
          title,
          source,
          publishedAt,
          url,
          imageUrl,
          videoUrl: buildYouTubeSearchUrl(title.split(" - ")[0] || title),
        });
      }
    } catch {
      // Ignore individual slow/unreachable feeds so other newspapers still succeed
    }
    return out;
  };

  const settled = await Promise.all(sources.map((s) => parseFeed(s)));
  const flat = settled.flat();

  // Group by newspaper/outlet name, sort each newest-first, and pick strictly 1 per newspaper on pass 1
  const bySource = new Map<string, NewsArticle[]>();
  const seenTitle = new Set<string>();
  const pubMs = (raw: string) => {
    const t = Date.parse(raw);
    return Number.isFinite(t) ? t : 0;
  };
  for (const art of flat) {
    const titleKey = art.title.split(" - ")[0].toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 48);
    if (!titleKey || seenTitle.has(titleKey)) continue;
    seenTitle.add(titleKey);
    const key = (art.source || "general").toLowerCase().replace(/\s+/g, " ").trim();
    const list = bySource.get(key) || [];
    list.push(art);
    bySource.set(key, list);
  }
  const buckets = Array.from(bySource.values())
    .map((list) => list.sort((a, b) => pubMs(b.publishedAt) - pubMs(a.publishedAt)))
    .sort((a, b) => pubMs(b[0]?.publishedAt || "") - pubMs(a[0]?.publishedAt || ""));

  const articles: NewsArticle[] = [];
  for (let round = 0; round < 6 && articles.length < 10; round++) {
    let added = false;
    for (const bucket of buckets) {
      if (round < bucket.length && articles.length < 10) {
        articles.push(bucket[round]);
        added = true;
      }
    }
    if (!added) break;
  }

  // Only fetch strictly topic-relevant photos (never blind Wikipedia guesses on full news headlines!)
  const topicPhotos = await fetchRelatedPhotos(clean, language, 4);
  const articlePhotos: WebPhoto[] = articles
    .filter((a) => a.imageUrl.startsWith("https://"))
    .map((a) => ({ title: a.title, imageUrl: a.imageUrl, pageUrl: a.url, source: a.source || "News" }));
  const seen = new Set<string>();
  const photos = [...articlePhotos, ...topicPhotos].filter((p) => {
    if (!p.imageUrl || seen.has(p.imageUrl)) return false;
    seen.add(p.imageUrl);
    return true;
  }).slice(0, 6);

  return { articles, photos };
}

function loadState(): DolphinServerState {
  try {
    if (fs.existsSync(STATE_FILE)) {
      const raw = fs.readFileSync(STATE_FILE, "utf8");
      const parsed = JSON.parse(raw) as Partial<DolphinServerState>;
      return {
        autonomousMode: parsed.autonomousMode ?? true,
        ownerName: parsed.ownerName || "Delphine",
        totalChatsHandled: Number(parsed.totalChatsHandled || 0),
        totalMediaGenerated: Number(parsed.totalMediaGenerated || 0),
        totalSocialPosts: Number(parsed.totalSocialPosts || 0),
        logs: Array.isArray(parsed.logs) ? parsed.logs.slice(0, 120) : [],
      };
    }
  } catch (err) {
    console.warn("Could not read state file, starting fresh:", err);
  }
  return {
    autonomousMode: true,
    ownerName: "Delphine",
    totalChatsHandled: 0,
    totalMediaGenerated: 0,
    totalSocialPosts: 0,
    logs: [],
  };
}

let state: DolphinServerState = loadState();

let persistTimer: ReturnType<typeof setTimeout> | null = null;
let persistInFlight = false;
let persistQueued = false;

async function flushStateToDisk(): Promise<void> {
  if (persistInFlight) {
    persistQueued = true;
    return;
  }
  persistInFlight = true;
  try {
    await fs.promises.mkdir(DATA_DIR, { recursive: true });
    const tmpFile = `${STATE_FILE}.tmp`;
    await fs.promises.writeFile(tmpFile, JSON.stringify(state, null, 2), "utf8");
    await fs.promises.rename(tmpFile, STATE_FILE);
  } catch (err) {
    console.warn("Could not persist state file (continuing in memory):", err);
  } finally {
    persistInFlight = false;
    if (persistQueued) {
      persistQueued = false;
      schedulePersist();
    }
  }
}

function schedulePersist() {
  if (persistTimer) return;
  persistTimer = setTimeout(() => {
    persistTimer = null;
    void flushStateToDisk();
  }, 400);
}

function addLog(category: ActivityLogEntry["category"], summary: string, status: ActivityLogEntry["status"] = "ok") {
  state.logs.unshift({
    id: `log_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
    timestamp: new Date().toISOString(),
    category,
    summary: summary.slice(0, 240),
    status,
  });
  if (state.logs.length > 150) {
    state.logs = state.logs.slice(0, 150);
  }
  schedulePersist();
}

function requireGeminiKey(res: Response): boolean {
  if (!GEMINI_API_KEY) {
    res.status(503).json({
      error: "GEMINI_API_KEY is not configured on the Render server. Add it in Render Environment Variables.",
    });
    return false;
  }
  return true;
}

const ALLOWED_TEXT_MODELS = new Set([
  "gemini-3.5-flash-lite",
  "gemini-3.8-flash",
  "gemini-3.5-flash",
]);

const TEXT_MODEL_FALLBACK_CHAIN = Array.from(
  new Set([
    GEMINI_TEXT_MODEL,
    GEMINI_REASONING_MODEL,
    "gemini-3.5-flash-lite",
    "gemini-3.8-flash",
    "gemini-3.5-flash",
  ])
);

const RETRYABLE_HTTP_STATUSES = new Set([429, 500, 502, 503, 504]);

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function resolveTextModel(requested?: unknown, useHigherReasoning = false): string {
  const candidate = String(requested || "").trim().toLowerCase();
  if (
    candidate === "gemini-3.8-flash" ||
    candidate === "gemini-4-hydrogen" ||
    candidate === "reasoning" ||
    candidate === "high"
  ) {
    return GEMINI_REASONING_MODEL;
  }
  if (
    candidate === "gemini-3.5-flash-lite" ||
    candidate === "gemini-2.5-flash" ||
    candidate === "lite" ||
    candidate === "fast"
  ) {
    return GEMINI_TEXT_MODEL;
  }
  if (ALLOWED_TEXT_MODELS.has(candidate)) {
    return candidate;
  }
  return useHigherReasoning ? GEMINI_REASONING_MODEL : GEMINI_TEXT_MODEL;
}

async function fetchGeminiOnce(
  model: string,
  body: Record<string, unknown>,
  timeoutMs = 15000
): Promise<{ ok: boolean; status: number; text: string }> {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(model)}:generateContent?key=${encodeURIComponent(GEMINI_API_KEY)}`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
      signal: controller.signal,
    });
    const text = await response.text();
    return { ok: response.ok, status: response.status, text };
  } finally {
    clearTimeout(timer);
  }
}

async function callGeminiGenerateContent(
  primaryModel: string,
  body: Record<string, unknown>,
  isImageRequest = false,
  timeoutMs?: number
): Promise<{ data: any; modelUsed: string }> {
  const candidates = isImageRequest
    ? Array.from(new Set([primaryModel, ...IMAGE_MODEL_FALLBACK_CHAIN])).slice(0, 6)
    : Array.from(new Set([primaryModel, ...TEXT_MODEL_FALLBACK_CHAIN])).slice(0, 3);

  const effectiveTimeout = timeoutMs ?? (isImageRequest ? 35000 : 14000);
  let lastError: Error = new Error("All Gemini models failed to respond.");
  let sawNotFound = false;

  for (let i = 0; i < candidates.length; i++) {
    const model = candidates[i];
    const maxAttempts = i === 0 ? 2 : 1;

    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      if (attempt > 1) {
        await sleep(160 + Math.floor(Math.random() * 120));
      } else if (i > 0) {
        await sleep(60);
      }

      try {
        const res = await fetchGeminiOnce(model, body, effectiveTimeout);
        if (res.ok) {
          if (model !== primaryModel || attempt > 1) {
            console.warn(
              `Gemini recovered via model=${model} (primary=${primaryModel}, attempt=${attempt})`
            );
            addLog(
              "system",
              `Fallback/retry succeeded: ${primaryModel} -> ${model} (attempt ${attempt})`,
              "info"
            );
          }
          return { data: JSON.parse(res.text), modelUsed: model };
        }

        lastError = new Error(`Gemini API HTTP ${res.status} (${model}): ${res.text.slice(0, 320)}`);

        // Fail fast on bad request / invalid API key errors
        if (res.status === 400 || res.status === 401 || res.status === 403) {
          throw lastError;
        }

        // Skip immediately to the next fallback model if this model is unavailable
        if (res.status === 404) {
          sawNotFound = true;
          console.warn(`Gemini model unavailable (404): ${model}; trying next fallback.`);
          break;
        }

        // Retry primary once on 429 / 503 / 5xx, otherwise move to next fallback model
        if (RETRYABLE_HTTP_STATUSES.has(res.status)) {
          console.warn(
            `Gemini HTTP ${res.status} on ${model} (attempt ${attempt}/${maxAttempts})`
          );
          if (attempt < maxAttempts) continue;
          break;
        }

        throw lastError;
      } catch (err: any) {
        const errMsg = err?.message || String(err);
        // Re-throw non-retryable HTTP errors directly
        if (err === lastError) {
          throw err;
        }
        lastError = new Error(
          err?.name === "AbortError"
            ? `Gemini timeout (${model})`
            : errMsg
        );
        console.warn(
          `Gemini error on ${model} (attempt ${attempt}/${maxAttempts}): ${lastError.message}`
        );
        if (attempt < maxAttempts) continue;
      }
    }
  }

  if (isImageRequest && sawNotFound) {
    const discovered = (await discoverImageModelsFromApi()).filter((m) => !candidates.includes(m));
    for (const model of discovered.slice(0, 3)) {
      try {
        const res = await fetchGeminiOnce(model, body, effectiveTimeout);
        if (res.ok) {
          addLog("system", `Image model auto-discovered: ${model}`, "info");
          return { data: JSON.parse(res.text), modelUsed: model };
        }
        lastError = new Error(`Gemini API HTTP ${res.status} (${model}): ${res.text.slice(0, 320)}`);
      } catch (err: any) {
        lastError = new Error(err?.name === "AbortError" ? `Gemini timeout (${model})` : (err?.message || String(err)));
      }
    }
  }

  throw lastError;
}

function extractGeminiText(data: any): string {
  const parts = data?.candidates?.[0]?.content?.parts;
  if (!Array.isArray(parts)) return "";
  return parts
    .map((p: any) => (typeof p?.text === "string" ? p.text : ""))
    .join("")
    .trim();
}

function extractGeminiImageBase64(data: any): { base64: string; mimeType: string } | null {
  const parts = data?.candidates?.[0]?.content?.parts;
  if (!Array.isArray(parts)) return null;
  for (const p of parts) {
    const inline = p?.inlineData || p?.inline_data;
    if (inline?.data && typeof inline.data === "string") {
      return { base64: inline.data, mimeType: inline.mimeType || inline.mime_type || "image/jpeg" };
    }
  }
  return null;
}

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "25mb" }));

// Security headers & strict CORS (no wildcard '*' on authenticated API routes)
const ALLOWED_ORIGINS = String(process.env.ALLOWED_ORIGINS || "")
  .split(",")
  .map((s) => s.trim())
  .filter(Boolean);
const IS_PRODUCTION = String(process.env.NODE_ENV || "").trim().toLowerCase() === "production";

app.use((req: Request, res: Response, next: NextFunction) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  res.setHeader("X-Frame-Options", "DENY");
  res.setHeader("Referrer-Policy", "no-referrer");
  const origin = String(req.headers.origin || "").trim();
  if (origin && ALLOWED_ORIGINS.includes(origin)) {
    res.setHeader("Access-Control-Allow-Origin", origin);
    res.setHeader("Vary", "Origin");
  }
  res.setHeader("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Requested-With");
  if (req.method === "OPTIONS") {
    res.sendStatus(204);
    return;
  }
  next();
});

function timingSafeTokenMatch(headerValue: string, expectedToken: string): boolean {
  if (!expectedToken) return false;
  const expected = `Bearer ${expectedToken}`;
  const a = crypto.createHash("sha256").update(headerValue, "utf8").digest();
  const b = crypto.createHash("sha256").update(expected, "utf8").digest();
  return crypto.timingSafeEqual(a, b);
}

// General API auth: enforced whenever DOLPHIN_API_TOKEN is set on Render
// (native public location-share receiver endpoint uses its own single-use URL token)
function requireApiAuth(req: Request, res: Response, next: NextFunction) {
  if (req.path.startsWith("/location-share/") && req.path !== "/location-share/create") {
    next();
    return;
  }
  if (!DOLPHIN_API_TOKEN) {
    const allowUnauth = String(process.env.ALLOW_UNAUTHENTICATED_API || "").trim().toLowerCase() === "true";
    if (IS_PRODUCTION && !allowUnauth) {
      res.status(503).json({
        error: "DOLPHIN_API_TOKEN is required in production. Configure it in Render Environment Variables.",
      });
      return;
    }
    next();
    return;
  }
  const auth = String(req.headers.authorization || "");
  if (timingSafeTokenMatch(auth, DOLPHIN_API_TOKEN)) {
    next();
    return;
  }
  res.status(401).json({ error: "Unauthorized: valid Bearer DOLPHIN_API_TOKEN required." });
}

// Strict admin/privileged auth: fails closed in production if DOLPHIN_API_TOKEN is missing
function requireAdminAuth(req: Request, res: Response, next: NextFunction) {
  if (!DOLPHIN_API_TOKEN) {
    if (IS_PRODUCTION) {
      res.status(503).json({
        error: "Admin endpoint disabled until DOLPHIN_API_TOKEN is configured in Render Environment Variables.",
      });
      return;
    }
    next();
    return;
  }
  const auth = String(req.headers.authorization || "");
  if (timingSafeTokenMatch(auth, DOLPHIN_API_TOKEN)) {
    next();
    return;
  }
  res.status(401).json({ error: "Unauthorized: admin Bearer DOLPHIN_API_TOKEN required." });
}

app.use("/api", requireApiAuth);

app.get("/", (_req: Request, res: Response) => {
  res.json({
    service: "DOLPHIN AI 10 (ROG) Backend",
    status: "online",
    authRequired: Boolean(DOLPHIN_API_TOKEN),
    autonomousMode: state.autonomousMode,
    geminiConfigured: Boolean(GEMINI_API_KEY),
    facebookConfigured: Boolean(FB_PAGE_ID && FB_ACCESS_TOKEN),
    instagramConfigured: Boolean(IG_USER_ID && FB_ACCESS_TOKEN),
  });
});

function healthPayload() {
  return {
    ok: true,
    service: "DOLPHIN AI 10 (ROG)",
    uptimeSeconds: Math.round(process.uptime()),
    authRequired: Boolean(DOLPHIN_API_TOKEN),
    autonomousMode: state.autonomousMode,
    geminiConfigured: Boolean(GEMINI_API_KEY),
    freeImageProviders: getFreeImageProviderStatus(),
    textModel: GEMINI_TEXT_MODEL,
    reasoningModel: GEMINI_REASONING_MODEL,
    fallbackModels: TEXT_MODEL_FALLBACK_CHAIN,
    facebookConfigured: Boolean(FB_PAGE_ID && FB_ACCESS_TOKEN),
    instagramConfigured: Boolean(IG_USER_ID && FB_ACCESS_TOKEN),
    supportedLanguages: Object.values(LANGUAGE_NAME_MAP).filter((v, i, arr) => arr.indexOf(v) === i),
    timestamp: new Date().toISOString(),
  };
}

app.get("/health", (_req: Request, res: Response) => {
  res.status(200).json(healthPayload());
});

app.get("/healthz", (_req: Request, res: Response) => {
  res.status(200).json(healthPayload());
});

app.post("/api/chat", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const {
      prompt = "",
      systemPrompt = DEFAULT_SYSTEM_PROMPT,
      history = [],
      imageBase64,
      imageMimeType = "image/jpeg",
      model,
      reasoningMode = false,
      isAutoReply = false,
      includeMedia = false,
      language = "Kirundi",
    } = req.body || {};
    const activeModel = resolveTextModel(model, Boolean(reasoningMode));

    const cleanPrompt = String(prompt || "").trim();
    if (!cleanPrompt && !imageBase64) {
      res.status(400).json({ error: "prompt or imageBase64 is required." });
      return;
    }

    const reqStartMs = Date.now();
    const contents: Array<{ role: "user" | "model"; parts: Array<Record<string, unknown>> }> = [];
    if (Array.isArray(history)) {
      for (const item of history.slice(-20)) {
        const text = String(item?.text || "").trim();
        if (!text) continue;
        const role: "user" | "model" =
          item?.role === "model" || item?.role === "assistant" ? "model" : "user";
        // Ensure Gemini receives strictly alternating roles starting with "user"
        if (contents.length === 0 && role === "model") continue;
        const prev = contents[contents.length - 1];
        if (prev && prev.role === role) {
          prev.parts.push({ text });
        } else {
          contents.push({ role, parts: [{ text }] });
        }
      }
    }

    const userParts: Array<Record<string, unknown>> = [];
    if (imageBase64 && typeof imageBase64 === "string") {
      userParts.push({
        inlineData: {
          mimeType: String(imageMimeType || "image/jpeg"),
          data: imageBase64.replace(/^data:[^;]+;base64,/, ""),
        },
      });
    }
    userParts.push({ text: cleanPrompt || "Describe and analyze this image clearly." });
    const lastTurn = contents[contents.length - 1];
    if (lastTurn && lastTurn.role === "user") {
      lastTurn.parts.push(...userParts);
    } else {
      contents.push({ role: "user", parts: userParts });
    }

    const mediaQuery = String(req.body?.mediaQuery || cleanPrompt).trim();
    const fastTokens = reasoningMode ? 2048 : 800;
    const mediaPromise = includeMedia && mediaQuery
      ? fetchRelatedPhotos(mediaQuery, String(language || "rn"), 3).catch(() => [])
      : Promise.resolve([] as WebPhoto[]);

    const [{ data, modelUsed }, relatedImages] = await Promise.all([
      callGeminiGenerateContent(
        activeModel,
        {
          systemInstruction: { parts: [{ text: String(systemPrompt || DEFAULT_SYSTEM_PROMPT) }] },
          contents,
          generationConfig: {
            maxOutputTokens: isAutoReply ? 140 : fastTokens,
            temperature: isAutoReply ? 0.35 : 0.7,
          },
        },
        false,
        reasoningMode ? 20000 : 12000
      ),
      mediaPromise,
    ]);

    const rawReply = extractGeminiText(data);
    if (isAutoReply && (!rawReply || rawReply.trim().split(/\s+/).length <= 1 && /^vyakozwe\.?$/i.test(rawReply.trim()))) {
      addLog("chat", `Auto-reply skipped empty/stub model reply (model=${modelUsed})`, "info");
      res.status(502).json({ error: "Empty auto-reply from model." });
      return;
    }
    const finalRaw = rawReply || "Vyakozwe.";
    const reply = isAutoReply ? sanitizeNoAiDisclosure(finalRaw) : finalRaw;
    state.totalChatsHandled += 1;
    addLog("chat", `Autonomous=${state.autonomousMode} | Model=${modelUsed} | Prompt: "${cleanPrompt.slice(0, 60)}"`, "ok");

    const latencyMs = Date.now() - reqStartMs;
    res.json({
      text: reply,
      reply,
      model: modelUsed,
      latencyMs,
      images: relatedImages,
      autonomousMode: state.autonomousMode,
    });
  } catch (err: any) {
    const message = err?.message || "Chat generation failed.";
    addLog("chat", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/chat/stream", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  const reqStartMs = Date.now();
  try {
    const {
      prompt = "",
      systemPrompt = DEFAULT_SYSTEM_PROMPT,
      history = [],
      imageBase64,
      imageMimeType = "image/jpeg",
      model,
      reasoningMode = false,
      isAutoReply = false,
    } = req.body || {};

    const cleanPrompt = String(prompt || "").trim();
    if (!cleanPrompt && !imageBase64) {
      res.status(400).json({ error: "prompt or imageBase64 is required." });
      return;
    }

    const activeModel = resolveTextModel(model, Boolean(reasoningMode));
    const contents: Array<{ role: "user" | "model"; parts: Array<Record<string, unknown>> }> = [];
    if (Array.isArray(history)) {
      for (const item of history.slice(-20)) {
        const text = String(item?.text || "").trim();
        if (!text) continue;
        const role: "user" | "model" =
          item?.role === "model" || item?.role === "assistant" ? "model" : "user";
        if (contents.length === 0 && role === "model") continue;
        const prev = contents[contents.length - 1];
        if (prev && prev.role === role) {
          prev.parts.push({ text });
        } else {
          contents.push({ role, parts: [{ text }] });
        }
      }
    }

    const userParts: Array<Record<string, unknown>> = [];
    if (imageBase64 && typeof imageBase64 === "string") {
      userParts.push({
        inlineData: {
          mimeType: String(imageMimeType || "image/jpeg"),
          data: imageBase64.replace(/^data:[^;]+;base64,/, ""),
        },
      });
    }
    userParts.push({ text: cleanPrompt || "Describe and analyze this image clearly." });
    const lastTurn = contents[contents.length - 1];
    if (lastTurn && lastTurn.role === "user") {
      lastTurn.parts.push(...userParts);
    } else {
      contents.push({ role: "user", parts: userParts });
    }

    const streamUrl = `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(activeModel)}:streamGenerateContent?alt=sse&key=${encodeURIComponent(GEMINI_API_KEY)}`;
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), reasoningMode ? 28000 : 18000);
    const upstream = await fetch(streamUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        systemInstruction: { parts: [{ text: String(systemPrompt || DEFAULT_SYSTEM_PROMPT) }] },
        contents,
        generationConfig: {
          maxOutputTokens: isAutoReply ? 140 : (reasoningMode ? 2048 : 900),
          temperature: isAutoReply ? 0.35 : 0.7,
        },
      }),
      signal: controller.signal,
    }).finally(() => clearTimeout(timer));

    if (!upstream.ok || !upstream.body) {
      const errText = await upstream.text().catch(() => "");
      res.status(502).json({ error: `Streaming HTTP ${upstream.status}: ${errText.slice(0, 200)}` });
      return;
    }

    res.setHeader("Content-Type", "text/event-stream; charset=utf-8");
    res.setHeader("Cache-Control", "no-cache");
    res.setHeader("Connection", "keep-alive");
    res.flushHeaders?.();

    const reader = upstream.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";
    let fullText = "";
    let ttftMs = 0;

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split("\n");
      buffer = lines.pop() || "";
      for (const rawLine of lines) {
        const line = rawLine.trim();
        if (!line.startsWith("data:")) continue;
        const jsonPart = line.slice(5).trim();
        if (!jsonPart || jsonPart === "[DONE]") continue;
        try {
          const parsed = JSON.parse(jsonPart) as any;
          const parts = parsed?.candidates?.[0]?.content?.parts;
          if (Array.isArray(parts)) {
            for (const p of parts) {
              const delta = String(p?.text || "");
              if (delta) {
                if (ttftMs === 0) ttftMs = Date.now() - reqStartMs;
                fullText += delta;
                res.write(`data: ${JSON.stringify({ delta })}\n\n`);
              }
            }
          }
        } catch {
          // ignore malformed partial SSE chunk
        }
      }
    }

    const finalReply = isAutoReply ? sanitizeNoAiDisclosure(fullText) : fullText;
    const latencyMs = Date.now() - reqStartMs;
    state.totalChatsHandled += 1;
    addLog("chat", `Stream=${activeModel} | TTFT=${ttftMs}ms | Total=${latencyMs}ms`, "ok");
    res.write(`data: ${JSON.stringify({ done: true, model: activeModel, ttftMs, latencyMs, text: finalReply })}\n\n`);
    res.end();
  } catch (err: any) {
    const message = err?.message || "Streaming failed.";
    addLog("chat", message, "error");
    if (!res.headersSent) {
      res.status(502).json({ error: message });
    } else {
      res.write(`data: ${JSON.stringify({ error: message, done: true })}\n\n`);
      res.end();
    }
  }
});

app.post("/api/media/search", async (req: Request, res: Response) => {
  try {
    const query = String(req.body?.query || "").trim();
    const language = String(req.body?.language || "rn").trim();
    const limit = Math.min(8, Math.max(1, Number(req.body?.limit || 4)));
    if (!query) {
      res.status(400).json({ error: "query is required." });
      return;
    }
    const images = await fetchRelatedPhotos(query, language, limit);
    res.json({ images, videoSearchUrl: buildYouTubeSearchUrl(query) });
  } catch (err: any) {
    res.status(502).json({ error: err?.message || "Media search failed." });
  }
});

app.get("/api/youtube/search", async (req: Request, res: Response) => {
  try {
    const query = String(req.query.q || "").trim();
    const limit = Math.min(10, Math.max(1, Number(req.query.limit || 6)));
    if (query.length < 2) {
      res.status(400).json({ videos: [], error: "Query parameter q is required." });
      return;
    }

    const ytApiKey = process.env.YOUTUBE_API_KEY || "";
    if (ytApiKey) {
      const apiUrl = `https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoEmbeddable=true&maxResults=${limit}&q=${encodeURIComponent(query)}&key=${encodeURIComponent(ytApiKey)}`;
      const r = await fetchWithTimeout(apiUrl, 8000);
      if (r.ok) {
        const data = (await r.json()) as any;
        const items = Array.isArray(data?.items) ? data.items : [];
        const videos = items
          .map((item: any) => {
            const videoId = String(item?.id?.videoId || "").trim();
            if (!/^[A-Za-z0-9_-]{11}$/.test(videoId)) return null;
            return {
              videoId,
              title: String(item?.snippet?.title || "YouTube Video").trim(),
              channel: String(item?.snippet?.channelTitle || "YouTube").trim(),
              durationText: "",
              thumbnailUrl:
                String(item?.snippet?.thumbnails?.high?.url || item?.snippet?.thumbnails?.medium?.url || "").trim() ||
                `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
            };
          })
          .filter(Boolean);
        res.json({ source: "youtube_data_api", videos });
        return;
      }
    }

    // Fallback: parse real live videoRenderer results from YouTube public search page (no key required)
    const searchUrl = `https://www.youtube.com/results?search_query=${encodeURIComponent(query)}&hl=en`;
    const r = await fetch(searchUrl, {
      headers: {
        "User-Agent": "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
        "Accept-Language": "en-US,en;q=0.9,fr;q=0.8",
      },
    });
    if (!r.ok) {
      res.status(502).json({ videos: [], error: `YouTube HTTP ${r.status}` });
      return;
    }
    const html = await r.text();
    const videos: Array<{ videoId: string; title: string; channel: string; durationText: string; thumbnailUrl: string }> = [];
    const seen = new Set<string>();
    const re = /"videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"[\s\S]{0,2200}?"title":\{"runs":\[\{"text":"((?:\\.|[^"\\])+)"\}\]/g;
    let m: RegExpExecArray | null;
    while ((m = re.exec(html)) !== null && videos.length < limit) {
      const videoId = m[1];
      if (seen.has(videoId)) continue;
      seen.add(videoId);
      const title = m[2].replace(/\\"/g, "\"").replace(/\\u0026/g, "&").replace(/\\\//g, "/").trim();
      videos.push({
        videoId,
        title,
        channel: "YouTube",
        durationText: "",
        thumbnailUrl: `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
      });
    }
    res.json({ source: "youtube_search", videos });
  } catch (err: any) {
    res.status(502).json({ videos: [], error: err?.message || "YouTube search failed." });
  }
});

app.post("/api/news", async (req: Request, res: Response) => {
  try {
    const query = String(req.body?.query || "Burundi Africa world news").trim();
    const language = String(req.body?.language || "rn").trim();
    const { articles, photos } = await fetchNewsArticlesWithMedia(query, language);
    const videoSearchUrl = buildYouTubeSearchUrl(`${query} news`);

    let summary = "";
    let modelUsed = "live-news-rss";
    if (GEMINI_API_KEY && articles.length > 0) {
      try {
        const langLabel = resolveLanguageName(language, "Kirundi");
        const headlineList = articles
          .map((a, i) => `${i + 1}. ${a.title} (${a.source || "News"}, ${a.publishedAt})`)
          .join("\n");
        const prompt = `Summarize these real current headlines clearly and warmly in ${langLabel} (4-6 short bullets, NO fabricated facts, NEVER say you are an AI or bot).\nTopic: ${query}\nHeadlines:\n${headlineList}`;
        const result = await callGeminiGenerateContent(
          GEMINI_TEXT_MODEL,
          {
            contents: [{ role: "user", parts: [{ text: prompt }] }],
            generationConfig: { maxOutputTokens: 600, temperature: 0.4 },
          },
          false,
          12000
        );
        summary = sanitizeNoAiDisclosure(extractGeminiText(result.data));
        modelUsed = result.modelUsed;
      } catch (err) {
        console.warn("News summarization fallback to raw headlines:", err);
      }
    }

    if (!summary) {
      summary = articles.length > 0
        ? `Amakuru agezweho kuri "${query}":\n` + articles.map((a, i) => `${i + 1}. ${a.title}`).join("\n")
        : `Nta makuru mashya abonetse kuri "${query}" ubu.`;
    }

    addLog("chat", `News fetched (${articles.length} articles, ${photos.length} photos): "${query.slice(0, 45)}"`, "ok");
    res.json({ summary, articles, images: photos, videoSearchUrl, model: modelUsed });
  } catch (err: any) {
    const message = err?.message || "Failed fetching news.";
    addLog("chat", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/image", async (req: Request, res: Response) => {
  try {
    const {
      prompt = "",
      aspectRatio = "1:1",
      sourceImageBase64,
      sourceImageMimeType = "image/jpeg",
    } = req.body || {};

    const cleanPrompt = String(prompt || "").trim();
    const hasSourcePhoto = Boolean(sourceImageBase64 && typeof sourceImageBase64 === "string");
    if (!cleanPrompt && !hasSourcePhoto) {
      res.status(400).json({ error: "prompt is required for image generation." });
      return;
    }

    const freeStatus = getFreeImageProviderStatus();

    // Photo editing requires an image-to-image model; never pretend a web search photo edited the user's photo.
    if (hasSourcePhoto) {
      if (GEMINI_API_KEY && freeStatus.paidGeminiImageAllowed) {
        const parts: Array<Record<string, unknown>> = [
          {
            inlineData: {
              mimeType: String(sourceImageMimeType || "image/jpeg"),
              data: String(sourceImageBase64).replace(/^data:[^;]+;base64,/, ""),
            },
          },
          { text: `${cleanPrompt || "Enhance this photo naturally."} Aspect ratio: ${aspectRatio}.` },
        ];
        const { data, modelUsed } = await callGeminiGenerateContent(
          GEMINI_IMAGE_MODEL,
          {
            contents: [{ role: "user", parts }],
            generationConfig: { responseModalities: ["IMAGE", "TEXT"] },
          },
          true
        );
        const img = extractGeminiImageBase64(data);
        if (img) {
          state.totalMediaGenerated += 1;
          addLog("image", `Edited image via Gemini (${aspectRatio})`, "ok");
          res.json({
            imageBase64: img.base64,
            mimeType: img.mimeType,
            dataUrl: `data:${img.mimeType};base64,${img.base64}`,
            provider: "gemini_paid",
            model: modelUsed,
            isGenerated: true,
            caption: `Ifoto yawe yahinduwe (${aspectRatio}).`,
          });
          return;
        }
      }
      res.status(503).json({
        error:
          "Guhindura ifoto kuri cloud ntibirahuzwa ku buntu (Gemini paid image irahagaritswe kugira nturihishwe). Koresha ibikoresho vyo kuri telefone muri Studio.",
      });
      return;
    }

    // 1. Try FREE AI image generators first (Cloudflare Workers AI Free, then Hugging Face Free)
    if (freeStatus.cloudflareConfigured || freeStatus.huggingFaceConfigured) {
      try {
        const { result } = await resolveFreeImage(cleanPrompt, String(aspectRatio), false);
        state.totalMediaGenerated += 1;
        addLog("image", `Generated FREE image via ${result.provider} (${aspectRatio}): "${cleanPrompt.slice(0, 45)}"`, "ok");
        res.json({
          imageBase64: result.imageBase64,
          mimeType: result.mimeType,
          dataUrl: `data:${result.mimeType};base64,${result.imageBase64}`,
          provider: result.provider,
          model: result.model,
          isGenerated: result.isGenerated,
          caption: result.caption,
        });
        return;
      } catch (err: any) {
        addLog("image", `Free AI image generators failed, trying fallback: ${err?.message || err}`, "info");
      }
    }

    // 2. Only call Gemini image generation if explicitly enabled by operator (prevents unwanted billing & 429 delays)
    if (GEMINI_API_KEY && freeStatus.paidGeminiImageAllowed) {
      try {
        const { data, modelUsed } = await callGeminiGenerateContent(
          GEMINI_IMAGE_MODEL,
          {
            contents: [{ role: "user", parts: [{ text: `${cleanPrompt} Aspect ratio: ${aspectRatio}.` }] }],
            generationConfig: { responseModalities: ["IMAGE", "TEXT"] },
          },
          true
        );
        const img = extractGeminiImageBase64(data);
        if (img) {
          state.totalMediaGenerated += 1;
          addLog("image", `Generated image via Gemini (${aspectRatio}): "${cleanPrompt.slice(0, 50)}"`, "ok");
          res.json({
            imageBase64: img.base64,
            mimeType: img.mimeType,
            dataUrl: `data:${img.mimeType};base64,${img.base64}`,
            provider: "gemini_paid",
            model: modelUsed,
            isGenerated: true,
            caption: `Ifoto yawe yakozwe (${aspectRatio}).`,
          });
          return;
        }
      } catch (err: any) {
        addLog("image", `Gemini image failed, falling back to free photo search: ${err?.message || err}`, "info");
      }
    }

    // 3. Always-free zero-key fallback: Openverse public Creative Commons photo search (honestly labeled isGenerated: false)
    const { result } = await resolveFreeImage(cleanPrompt, String(aspectRatio), true);
    state.totalMediaGenerated += 1;
    addLog("image", `Returned free Openverse photo for "${cleanPrompt.slice(0, 45)}"`, "ok");
    res.json({
      imageBase64: result.imageBase64,
      mimeType: result.mimeType,
      dataUrl: `data:${result.mimeType};base64,${result.imageBase64}`,
      provider: result.provider,
      model: result.model,
      isGenerated: result.isGenerated,
      license: result.license,
      creator: result.creator,
      sourceUrl: result.sourceUrl,
      caption: result.caption,
    });
  } catch (err: any) {
    const message = err?.message || "Image generation failed.";
    addLog("image", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/planner", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const instructions = String(req.body?.instructions || "").trim();
    if (!instructions) {
      res.status(400).json({ error: "instructions is required." });
      return;
    }

    const prompt = `Convert Delphine's instructions for tomorrow into ONLY a raw JSON array (no markdown fences).
Each item: {"title": string, "details": string, "actionType": "sms_draft"|"whatsapp_draft"|"call_reminder"|"open_url"|"ai_task"|"note_reminder", "target": string, "scheduledTime": "HH:mm"}.
Keep the user's language (Kirundi/English/French/Swahili).
Instructions:
${instructions}`;

    const activeModel = resolveTextModel(req.body?.model);
    const { data, modelUsed } = await callGeminiGenerateContent(activeModel, {
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: { responseMimeType: "application/json" },
    });

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("[");
    const end = rawText.lastIndexOf("]");
    const actions = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : [];

    addLog("planner", `Created ${actions.length} planned actions (${modelUsed})`, "ok");
    res.json({ actions, text: rawText, model: modelUsed });
  } catch (err: any) {
    const message = err?.message || "Planner failed.";
    addLog("planner", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/studio/script", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const {
      story = "",
      style = "Hollywood Realistic",
      language = "Kirundi",
      characters = [],
      directorName = "Delphine",
      photosBase64 = [],
    } = req.body || {};
    const parts: Array<Record<string, unknown>> = [];
    const photoList = Array.isArray(photosBase64) ? photosBase64.slice(0, 6) : [];
    for (let i = 0; i < photoList.length; i++) {
      parts.push({ text: `Photo ${i + 1}:` });
      parts.push({
        inlineData: {
          mimeType: "image/jpeg",
          data: String(photoList[i]).replace(/^data:[^;]+;base64,/, ""),
        },
      });
    }

    const castSummary = Array.isArray(characters) && characters.length > 0
      ? characters.slice(0, 8).map((c: any) =>
          `${c.name || "Umukinnyi"} (${c.isLead ? "Lead" : "Supporting"}, ${c.voiceGender || "voice"}, emotion: ${c.emotion || "neutral"})`
        ).join(", ")
      : "Create fitting named characters from the story.";

    const sceneInstruction =
      photoList.length > 0
        ? `Create EXACTLY ${photoList.length} dramatic scenes matching the provided photos in order. Keep each person's appearance/clothing faithful to their reference photo.`
        : "Create EXACTLY 5 dramatic cinema scenes with a clear Beginning, Middle, Climax, and Ending.";

    parts.push({
      text: `You are ROG AI FILM STUDIO's professional cinema director (directed by ${directorName}). Output ONLY valid JSON:
{"title": string, "caption": string, "hashtags": string, "scenes": [{"sceneNumber": number, "title": string, "location": string, "speaker": string, "emotion": "joy"|"sadness"|"anger"|"fear"|"love"|"calm", "narration": string, "cameraDirection": string, "visualPrompt": string}]}.
${sceneInstruction}
Cast: ${castSummary}
Primary Language: ${language} (write title, caption, scene titles, and spoken dialogue/narration in natural ${language}).
Keep visualPrompt and cameraDirection in English, describing realistic character movement, posture, facial emotion, and natural lighting (never describe text overlays).
Visual style: ${style}.
Story: ${String(story || "").trim()}`,
    });

    const activeModel = resolveTextModel(req.body?.model);
    const { data } = await callGeminiGenerateContent(
      activeModel,
      {
        contents: [{ role: "user", parts }],
        generationConfig: { responseMimeType: "application/json", maxOutputTokens: 1600 },
      },
      false,
      24000
    );

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};

    addLog("studio", `Generated screenplay "${parsed.title || "Dolphin Film"}"`, "ok");
    res.json(parsed);
  } catch (err: any) {
    const message = err?.message || "Studio script failed.";
    addLog("studio", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/studio/scene-image", async (req: Request, res: Response) => {
  try {
    const { prompt = "", style = "Cinematic Realistic", aspectRatio = "16:9", sceneNumber = 1 } = req.body || {};
    const cleanPrompt = String(prompt || "").trim();
    if (!cleanPrompt) {
      res.status(400).json({ error: "prompt is required for scene image." });
      return;
    }

    const freeStatus = getFreeImageProviderStatus();
    if (freeStatus.cloudflareConfigured || freeStatus.huggingFaceConfigured) {
      try {
        const { result } = await resolveFreeImage(`${cleanPrompt} ${style}`, String(aspectRatio), false);
        state.totalMediaGenerated += 1;
        addLog("studio", `Generated free scene ${sceneNumber} image via ${result.provider}`, "ok");
        res.json({
          imageBase64: result.imageBase64,
          mimeType: result.mimeType,
          dataUrl: `data:${result.mimeType};base64,${result.imageBase64}`,
          provider: result.provider,
          isGenerated: result.isGenerated,
        });
        return;
      } catch (err: any) {
        addLog("studio", `Free scene image generator failed, trying fallback: ${err?.message || err}`, "info");
      }
    }

    if (GEMINI_API_KEY && freeStatus.paidGeminiImageAllowed) {
      try {
        const { data } = await callGeminiGenerateContent(
          GEMINI_IMAGE_MODEL,
          {
            contents: [{ role: "user", parts: [{ text: `${cleanPrompt} Style: ${style}. Aspect ratio: ${aspectRatio}. No text overlays.` }] }],
            generationConfig: { responseModalities: ["IMAGE", "TEXT"] },
          },
          true
        );
        const img = extractGeminiImageBase64(data);
        if (img) {
          state.totalMediaGenerated += 1;
          addLog("studio", `Generated scene ${sceneNumber} image via Gemini`, "ok");
          res.json({
            imageBase64: img.base64,
            mimeType: img.mimeType,
            dataUrl: `data:${img.mimeType};base64,${img.base64}`,
            provider: "gemini_paid",
            isGenerated: true,
          });
          return;
        }
      } catch (err: any) {
        addLog("studio", `Gemini scene image failed, using free photo fallback: ${err?.message || err}`, "info");
      }
    }

    const { result } = await resolveFreeImage(cleanPrompt, String(aspectRatio), true);
    state.totalMediaGenerated += 1;
    addLog("studio", `Returned free Openverse photo for scene ${sceneNumber}`, "ok");
    res.json({
      imageBase64: result.imageBase64,
      mimeType: result.mimeType,
      dataUrl: `data:${result.mimeType};base64,${result.imageBase64}`,
      provider: result.provider,
      isGenerated: result.isGenerated,
      license: result.license,
      sourceUrl: result.sourceUrl,
      caption: result.caption,
    });
  } catch (err: any) {
    const message = err?.message || "Scene image generation failed.";
    addLog("studio", message, "error");
    res.status(502).json({ error: message });
  }
});

// Universal AI Tutor & Daily Practice Coach
app.post("/api/learn/lesson", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const {
      topic = "",
      level = "Beginner",
      language = "Kirundi",
      lessonNumber = 1,
      previousSummary = "",
    } = req.body || {};

    const cleanTopic = String(topic || "").trim();
    if (!cleanTopic) {
      res.status(400).json({ error: "topic is required." });
      return;
    }

    const num = Math.max(1, Number(lessonNumber || 1));
    const prompt = `You are Dolphin AI's world-class universal teacher. Teach Lesson #${num} on "${cleanTopic}" (Level: ${level}).
Reply strictly in ${language}.
${previousSummary ? `Previous lesson summary: ${String(previousSummary).slice(0, 400)}` : "This is the student's first lesson on this subject."}

Return ONLY valid raw JSON (no markdown fences):
{
  "title": "Short engaging title for Lesson ${num}",
  "summary": "Clear step-by-step explanation with real-world examples (150-260 words, easy to read on a phone)",
  "keyPoints": ["key takeaway 1", "key takeaway 2", "key takeaway 3", "key takeaway 4"],
  "miniExercise": "One practical task the learner can do right now in 2-5 minutes",
  "nextLessonTitle": "Suggested title for Lesson ${num + 1}"
}`;

    const activeModel = resolveTextModel(req.body?.model);
    const { data } = await callGeminiGenerateContent(activeModel, {
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: { responseMimeType: "application/json" },
    });

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};

    addLog("learn", `Generated lesson #${num} for "${cleanTopic.slice(0, 45)}"`, "ok");
    res.json({
      lessonNumber: num,
      title: String(parsed.title || `${cleanTopic} - Lesson ${num}`),
      summary: String(parsed.summary || rawText),
      keyPoints: Array.isArray(parsed.keyPoints) ? parsed.keyPoints.map(String).slice(0, 6) : [],
      miniExercise: String(parsed.miniExercise || ""),
      nextLessonTitle: String(parsed.nextLessonTitle || ""),
    });
  } catch (err: any) {
    const message = err?.message || "Failed generating lesson.";
    addLog("learn", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/learn/quiz", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const {
      topic = "",
      level = "Beginner",
      language = "Kirundi",
      lessonTitle = "",
      lessonSummary = "",
      count = 4,
    } = req.body || {};

    const cleanTopic = String(topic || "").trim();
    if (!cleanTopic) {
      res.status(400).json({ error: "topic is required." });
      return;
    }

    const qCount = Math.min(6, Math.max(3, Number(count || 4)));
    const prompt = `You are Dolphin AI's interactive Daily Practice Coach. Create a ${qCount}-question hands-on practice session for "${cleanTopic}" (Level: ${level}).
Reply strictly in ${language}.
${lessonTitle ? `Focus on lesson "${lessonTitle}".` : ""}
${lessonSummary ? `Context: ${String(lessonSummary).slice(0, 500)}` : ""}

Include mostly multiple-choice questions ("mcq" with 4 clear options and 0-based "correctIndex") plus 1 open-ended practical question ("open" with "sampleAnswer").
Return ONLY valid raw JSON (no markdown fences):
{
  "sessionTitle": "Daily Practice title",
  "questions": [
    {
      "id": "q1",
      "type": "mcq",
      "prompt": "Question text",
      "options": ["Option A", "Option B", "Option C", "Option D"],
      "correctIndex": 0,
      "explanation": "Short friendly explanation"
    },
    {
      "id": "q${qCount}",
      "type": "open",
      "prompt": "Short answer / real-life practice prompt",
      "sampleAnswer": "Strong sample answer",
      "explanation": "Coaching tip"
    }
  ]
}`;

    const activeModel = resolveTextModel(req.body?.model);
    const { data } = await callGeminiGenerateContent(activeModel, {
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: { responseMimeType: "application/json" },
    });

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};
    const questions = Array.isArray(parsed.questions) ? parsed.questions : [];

    addLog("learn", `Created ${questions.length}-question practice for "${cleanTopic.slice(0, 40)}"`, "ok");
    res.json({
      sessionTitle: String(parsed.sessionTitle || `Practice: ${cleanTopic}`),
      questions,
    });
  } catch (err: any) {
    const message = err?.message || "Failed generating practice quiz.";
    addLog("learn", message, "error");
    res.status(502).json({ error: message });
  }
});

app.post("/api/learn/grade", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const {
      topic = "",
      language = "Kirundi",
      question = "",
      userAnswer = "",
      sampleAnswer = "",
    } = req.body || {};

    const cleanAnswer = String(userAnswer || "").trim();
    if (!cleanAnswer) {
      res.status(400).json({ error: "userAnswer is required." });
      return;
    }

    const prompt = `You are Dolphin AI, a warm and encouraging personal teacher grading a student's practice answer.
Subject: ${topic}
Question: ${question}
Reference answer: ${sampleAnswer}
Student answer: ${cleanAnswer}
Reply strictly in ${language}.

Return ONLY valid raw JSON (no markdown fences):
{
  "score": 0,
  "passed": true,
  "feedback": "Encouraging coaching feedback explaining what is good and what to improve (2-4 short sentences)",
  "betterAnswer": "Concise ideal answer in ${language}"
}
Note: score must be an integer from 0 to 100. passed is true when score >= 60.`;

    const activeModel = resolveTextModel(req.body?.model);
    const { data } = await callGeminiGenerateContent(activeModel, {
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: { responseMimeType: "application/json" },
    });

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};
    const score = Math.min(100, Math.max(0, Math.round(Number(parsed.score ?? 70))));

    res.json({
      score,
      passed: typeof parsed.passed === "boolean" ? parsed.passed : score >= 60,
      feedback: String(parsed.feedback || ""),
      betterAnswer: String(parsed.betterAnswer || sampleAnswer),
    });
  } catch (err: any) {
    const message = err?.message || "Failed grading answer.";
    addLog("learn", message, "error");
    res.status(502).json({ error: message });
  }
});

// Public Photo / Reverse Image Lookup (extracts visible text, handles, public cues & related public photos)
app.post("/api/photo-search", async (req: Request, res: Response) => {
  try {
    const rawBase64 = String(req.body?.imageBase64 || "").trim();
    const mimeType = String(req.body?.mimeType || "image/jpeg").trim();
    const hintQuery = String(req.body?.hintQuery || "").trim().slice(0, 120);
    const language = String(req.body?.language || "rn").trim().toLowerCase();

    if (!rawBase64 && !hintQuery) {
      res.status(400).json({ error: "imageBase64 or hintQuery is required." });
      return;
    }
    if (rawBase64.length > 8_500_000) {
      res.status(413).json({ error: "Image is too large (max ~6MB)." });
      return;
    }

    const langName =
      language === "en" ? "English" : language === "fr" ? "French" : language === "sw" ? "Swahili" : "Kirundi";

    let summary = "";
    let visibleHints: string[] = [];
    let searchQueries: string[] = [];
    let publicName = "";

    if (rawBase64 && GEMINI_API_KEY) {
      const prompt = `Analyze this image carefully to help the user find PUBLIC web/social results.
User hint: "${hintQuery || "none"}"

Rules (STRICT):
1. Do NOT invent, guess, or fabricate the real name or phone number of a private individual from their face.
2. DO extract every visible clue: readable text, usernames/@handles, watermarks, website URLs, brand/logo names, sports jerseys, event banners, landmarks, or clearly famous public figures/celebrities.
3. Suggest concise web/social search queries based strictly on visible clues and the user hint.
4. Explain honestly in ${langName} what you see and note briefly that private WhatsApp/imo accounts cannot be scanned automatically.

Return ONLY valid raw JSON (no markdown fences):
{
  "summary": "Short clear explanation in ${langName}",
  "publicName": "Only if a clearly famous public figure, brand, or visible name/handle appears, otherwise empty string",
  "visibleHints": ["clue 1", "clue 2"],
  "searchQueries": ["query 1", "query 2"]
}`;

      const activeModel = resolveTextModel(req.body?.model);
      const { data } = await callGeminiGenerateContent(activeModel, {
        contents: [
          {
            role: "user",
            parts: [
              { text: prompt },
              {
                inlineData: {
                  mimeType: mimeType.startsWith("image/") ? mimeType : "image/jpeg",
                  data: rawBase64,
                },
              },
            ],
          },
        ],
        generationConfig: { responseMimeType: "application/json" },
      });

      const rawText = extractGeminiText(data);
      const start = rawText.indexOf("{");
      const end = rawText.lastIndexOf("}");
      const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};
      summary = sanitizeNoAiDisclosure(String(parsed.summary || ""));
      publicName = String(parsed.publicName || "").trim().slice(0, 80);
      visibleHints = Array.isArray(parsed.visibleHints)
        ? parsed.visibleHints.map((v: any) => String(v || "").trim()).filter(Boolean).slice(0, 8)
        : [];
      searchQueries = Array.isArray(parsed.searchQueries)
        ? parsed.searchQueries.map((v: any) => String(v || "").trim()).filter(Boolean).slice(0, 6)
        : [];
    }

    const primaryQuery = (hintQuery || publicName || searchQueries[0] || visibleHints[0] || "").trim();
    const relatedPhotos = primaryQuery.length >= 2 ? await fetchRelatedPhotos(primaryQuery, language, 6) : [];
    const encoded = encodeURIComponent(primaryQuery);

    const socialLinks = primaryQuery
      ? [
          { platform: "Facebook", url: `https://www.facebook.com/search/people/?q=${encoded}` },
          { platform: "Instagram", url: `https://www.google.com/search?q=${encodeURIComponent(`site:instagram.com "${primaryQuery}"`)}` },
          { platform: "X", url: `https://x.com/search?q=${encoded}&f=user` },
          { platform: "TikTok", url: `https://www.tiktok.com/search/user?q=${encoded}` },
          { platform: "LinkedIn", url: `https://www.linkedin.com/search/results/people/?keywords=${encoded}` },
          { platform: "YouTube", url: `https://www.youtube.com/results?search_query=${encoded}` },
          { platform: "Google Images", url: `https://www.google.com/search?tbm=isch&q=${encoded}` },
        ]
      : [];

    if (!summary) {
      summary = primaryQuery
        ? `Nteguye ibikorwa vyo kurondera "${primaryQuery}" kuri Facebook, Instagram, X, TikTok, LinkedIn na Google Images.`
        : "Koresha Google Lens kugira urondere iyi foto kuri internet yose (Facebook, Instagram, X, n'izindi).";
    }

    addLog("social", `Photo search analyzed (query="${primaryQuery || "image-only"}")`, "ok");
    res.json({
      summary,
      primaryQuery,
      publicName,
      visibleHints,
      searchQueries,
      relatedPhotos,
      socialLinks,
    });
  } catch (err: any) {
    const message = err?.message || "Photo search failed.";
    addLog("social", message, "error");
    res.status(502).json({ error: message });
  }
});

// Autonomous Mode ("Run While Away")
app.get("/api/autonomous/status", (_req: Request, res: Response) => {
  res.json({
    autonomousMode: state.autonomousMode,
    ownerName: state.ownerName,
    totalChatsHandled: state.totalChatsHandled,
    totalMediaGenerated: state.totalMediaGenerated,
    totalSocialPosts: state.totalSocialPosts,
    geminiConfigured: Boolean(GEMINI_API_KEY),
    facebookConfigured: Boolean(FB_PAGE_ID && FB_ACCESS_TOKEN),
  });
});

app.post("/api/autonomous/status", requireAdminAuth, (req: Request, res: Response) => {
  if (typeof req.body?.autonomousMode === "boolean") {
    state.autonomousMode = req.body.autonomousMode;
    addLog("autonomous", `Autonomous Mode set to ${state.autonomousMode ? "ACTIVE" : "PAUSED"}`, "info");
  }
  res.json({ autonomousMode: state.autonomousMode });
});

app.get("/api/admin/logs", requireAdminAuth, (_req: Request, res: Response) => {
  res.json({
    ownerName: state.ownerName,
    autonomousMode: state.autonomousMode,
    totalChatsHandled: state.totalChatsHandled,
    totalMediaGenerated: state.totalMediaGenerated,
    totalSocialPosts: state.totalSocialPosts,
    logs: state.logs.slice(0, 60),
  });
});

// Real Facebook Graph API endpoints (never fake stats!)
app.get("/api/social/facebook/status", async (_req: Request, res: Response) => {
  if (!FB_PAGE_ID || !FB_ACCESS_TOKEN) {
    res.json({
      connected: false,
      missing: [
        ...(!FB_PAGE_ID ? ["FB_PAGE_ID"] : []),
        ...(!FB_ACCESS_TOKEN ? ["FB_ACCESS_TOKEN"] : []),
      ],
      message: "Set FB_PAGE_ID and FB_ACCESS_TOKEN in Render Environment Variables to connect your Facebook Page.",
    });
    return;
  }
  try {
    const url = `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}?fields=id,name,followers_count,fan_count&access_token=${encodeURIComponent(FB_ACCESS_TOKEN)}`;
    const r = await fetch(url);
    const data = (await r.json()) as any;
    if (!r.ok || data?.error) {
      res.status(502).json({
        connected: false,
        error: data?.error?.message || `Facebook Graph API HTTP ${r.status}`,
      });
      return;
    }
    res.json({
      connected: true,
      pageId: data.id,
      pageName: data.name,
      followers: Number(data.followers_count || data.fan_count || 0),
    });
  } catch (err: any) {
    res.status(502).json({ connected: false, error: err?.message || "Failed contacting Facebook Graph API." });
  }
});

app.get("/api/social/facebook/analytics", async (_req: Request, res: Response) => {
  if (!FB_PAGE_ID || !FB_ACCESS_TOKEN) {
    res.status(400).json({
      connected: false,
      error: "Facebook Page is not connected. Add FB_PAGE_ID and FB_ACCESS_TOKEN on your Render server.",
    });
    return;
  }
  try {
    const pageUrl = `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}?fields=id,name,followers_count,fan_count,posts.limit(10){id,message,created_time,shares,likes.summary(true),comments.summary(true)}&access_token=${encodeURIComponent(FB_ACCESS_TOKEN)}`;
    const r = await fetch(pageUrl);
    const data = (await r.json()) as any;
    if (!r.ok || data?.error) {
      throw new Error(data?.error?.message || `Facebook Graph API HTTP ${r.status}`);
    }

    const posts = Array.isArray(data?.posts?.data) ? data.posts.data : [];
    let likes = 0;
    let comments = 0;
    let shares = 0;
    for (const p of posts) {
      likes += Number(p?.likes?.summary?.total_count || 0);
      comments += Number(p?.comments?.summary?.total_count || 0);
      shares += Number(p?.shares?.count || 0);
    }

    res.json({
      connected: true,
      pageId: data.id,
      pageName: data.name,
      followers: Number(data.followers_count || data.fan_count || 0),
      likes,
      comments,
      shares,
      views: 0, // Page video views require read_insights permission per video
      recentPosts: posts.map((p: any) => ({
        id: p.id,
        message: String(p.message || "").slice(0, 120),
        createdTime: p.created_time || "",
        likes: Number(p?.likes?.summary?.total_count || 0),
        comments: Number(p?.comments?.summary?.total_count || 0),
        shares: Number(p?.shares?.count || 0),
      })),
    });
  } catch (err: any) {
    const message = err?.message || "Failed loading Facebook analytics.";
    addLog("facebook", message, "error");
    res.status(502).json({ connected: false, error: message });
  }
});

app.get("/api/social/facebook/photos", async (req: Request, res: Response) => {
  const rawLimit = Number(req.query.limit ?? 2);
  const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(Math.round(rawLimit), 1), 10) : 2;
  if (!FB_PAGE_ID || !FB_ACCESS_TOKEN) {
    res.json({
      connected: false,
      photos: [],
      message:
        "Facebook Page is not connected. Meta blocks automatic access to personal Facebook profiles. Set FB_PAGE_ID and FB_ACCESS_TOKEN on Render to fetch Page photos automatically.",
    });
    return;
  }
  try {
    const url = `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/photos?type=uploaded&fields=id,name,images,source,link,created_time&limit=${limit}&access_token=${encodeURIComponent(FB_ACCESS_TOKEN)}`;
    const r = await fetch(url);
    const data = (await r.json()) as any;
    if (!r.ok || data?.error) {
      throw new Error(data?.error?.message || `Facebook Graph API HTTP ${r.status}`);
    }
    const items = Array.isArray(data?.data) ? data.data : [];
    const photos = items
      .map((p: any) => {
        const imgs = Array.isArray(p?.images) ? p.images : [];
        const bestImg = imgs.find((im: any) => typeof im?.source === "string" && im.source.startsWith("https://"))?.source || "";
        const sourceUrl = typeof p?.source === "string" && p.source.startsWith("https://") ? p.source : "";
        const imageUrl = bestImg || sourceUrl;
        if (!imageUrl) return null;
        return {
          id: String(p?.id || ""),
          title: String(p?.name || "Facebook Page Photo").slice(0, 120),
          imageUrl,
          pageUrl: typeof p?.link === "string" ? p.link : "",
          createdTime: String(p?.created_time || ""),
          source: "Facebook Page",
        };
      })
      .filter(Boolean);
    res.json({
      connected: true,
      pageId: FB_PAGE_ID,
      photos,
      count: photos.length,
    });
  } catch (err: any) {
    const message = err?.message || "Failed loading Facebook Page photos.";
    addLog("facebook", message, "error");
    res.status(502).json({ connected: false, photos: [], error: message });
  }
});

app.post("/api/social/facebook/post", requireAdminAuth, async (req: Request, res: Response) => {
  if (!FB_PAGE_ID || !FB_ACCESS_TOKEN) {
    res.status(400).json({
      ok: false,
      error: "FB_PAGE_ID and FB_ACCESS_TOKEN must be set on your Render server before publishing.",
    });
    return;
  }
  try {
    const { message = "", videoUrl = "", link = "", scheduledTimeUnix } = req.body || {};
    const cleanMessage = String(message || "").trim();
    if (!cleanMessage && !videoUrl && !link) {
      res.status(400).json({ ok: false, error: "message, videoUrl, or link is required." });
      return;
    }

    const endpoint = videoUrl
      ? `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/videos`
      : `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/feed`;

    const params = new URLSearchParams();
    params.set("access_token", FB_ACCESS_TOKEN);
    if (videoUrl) {
      params.set("file_url", String(videoUrl));
      if (cleanMessage) params.set("description", cleanMessage);
    } else {
      if (cleanMessage) params.set("message", cleanMessage);
      if (link) params.set("link", String(link));
    }
    if (scheduledTimeUnix && Number(scheduledTimeUnix) > Math.floor(Date.now() / 1000) + 600) {
      params.set("published", "false");
      params.set("scheduled_publish_time", String(Math.floor(Number(scheduledTimeUnix))));
    }

    const r = await fetch(endpoint, { method: "POST", body: params });
    const data = (await r.json()) as any;
    if (!r.ok || data?.error) {
      throw new Error(data?.error?.message || `Facebook publish HTTP ${r.status}`);
    }

    state.totalSocialPosts += 1;
    addLog("facebook", `Published post ${data.id || ""} to Facebook Page`, "ok");
    res.json({ ok: true, postId: data.id || data.post_id || "", message: "Published to Facebook Page." });
  } catch (err: any) {
    const message = err?.message || "Facebook publish failed.";
    addLog("facebook", message, "error");
    res.status(502).json({ ok: false, error: message });
  }
});

// Read-only Self-Diagnostics endpoint (never alters existing connections)
app.get("/api/diagnostics", requireAdminAuth, async (_req: Request, res: Response) => {
  const jobDiag = await jobStore.getDiagnostics();
  res.json({
    ok: true,
    service: "DOLPHIN AI 10 (ROG) Backend",
    uptimeSeconds: Math.round(process.uptime()),
    authConfigured: Boolean(DOLPHIN_API_TOKEN),
    autonomousMode: state.autonomousMode,
    geminiConfigured: Boolean(GEMINI_API_KEY),
    freeImageProviders: getFreeImageProviderStatus(),
    facebookConfigured: Boolean(FB_PAGE_ID && FB_ACCESS_TOKEN),
    instagramConfigured: Boolean(IG_USER_ID && FB_ACCESS_TOKEN),
    textModel: GEMINI_TEXT_MODEL,
    reasoningModel: GEMINI_REASONING_MODEL,
    imageModel: GEMINI_IMAGE_MODEL,
    stats: {
      totalChatsHandled: state.totalChatsHandled,
      totalMediaGenerated: state.totalMediaGenerated,
      totalSocialPosts: state.totalSocialPosts,
      logCount: state.logs.length,
      persistentJobCount: jobDiag.totalJobs,
      queuedJobCount: jobDiag.queuedCount,
      runningJobCount: jobDiag.runningCount,
      failedJobCount: jobDiag.failedCount,
    },
    jobStorage: jobDiag,
    externalConnections: {
      render: "active (this server)",
      firebase: "not configured (Render + Android Room architecture active)",
      github: "external / managed outside this server",
    },
    timestamp: new Date().toISOString(),
  });
});

// Document Intelligence endpoint (supports plain text, PDF, and images via inlineData)
app.post("/api/document/analyze", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const text = String(req.body?.text || "").trim().slice(0, 16000);
    const fileBase64 = String(req.body?.fileBase64 || "").trim();
    const mimeType = String(req.body?.mimeType || "application/pdf").trim().toLowerCase();
    const fileName = String(req.body?.fileName || "document").trim().slice(0, 120);
    const task = String(req.body?.task || "summarize").trim().toLowerCase();
    const language = String(req.body?.language || "rn").trim().toLowerCase();

    if (!text && !fileBase64) {
      res.status(400).json({ error: "text or fileBase64 is required for document analysis." });
      return;
    }
    const allowedMimePrefixes = ["application/pdf", "image/", "text/"];
    if (fileBase64 && !allowedMimePrefixes.some((p) => mimeType.startsWith(p))) {
      res.status(400).json({ error: `Unsupported mimeType: ${mimeType}` });
      return;
    }
    if (fileBase64.length > 9_000_000) {
      res.status(413).json({ error: "File too large (max ~6 MB encoded)." });
      return;
    }

    const langName = resolveLanguageName(language, "Kirundi");
    const taskPrompt =
      task === "translate"
        ? `Translate this document accurately into ${langName}.`
        : task === "extract"
        ? `Extract key facts, dates, numbers, names, and action items as clear bullet points in ${langName}.`
        : task === "ocr_extract"
        ? `Transcribe all visible text accurately from this photograph/document, preserving structure and numbers. Add a short 2-line summary in ${langName} at the end.`
        : task === "business_letter"
        ? `Draft a polished, formal business letter in ${langName} based strictly on the provided notes (include Date, Recipient, Subject, Body, Closing, Signature placeholder).`
        : task === "contract"
        ? `Draft a clear, structured draft agreement/contract outline in ${langName} based on the provided notes (include Parties, Scope, Terms, Payment/Obligations, Termination, Signature lines) and note that it should be reviewed by a lawyer before signing.`
        : task === "report"
        ? `Create a concise executive report with sections (Summary, Key Findings, Next Steps) in ${langName}.`
        : `Summarize this document clearly and concisely in ${langName} using short bullets and a 1-line takeaway.`;

    const parts: any[] = [];
    if (fileBase64) {
      parts.push({
        inlineData: {
          mimeType,
          data: fileBase64,
        },
      });
    }
    parts.push({
      text: text
        ? `${taskPrompt}\n\nFile: ${fileName}\nDocument:\n${text}`
        : `${taskPrompt}\n\nFile: ${fileName}\nInspect the attached document thoroughly and ground every point strictly in what is visible/readable.`,
    });

    const activeModel = resolveTextModel(req.body?.model, Boolean(fileBase64));
    const { data, modelUsed } = await callGeminiGenerateContent(activeModel, {
      contents: [{ role: "user", parts }],
      generationConfig: { maxOutputTokens: 1600, temperature: 0.25 },
    });
    const result = extractGeminiText(data).trim();
    const verified = result.length >= 12;
    addLog("system", `Document analyzed (task=${task}, file=${fileName}, verified=${verified}, model=${modelUsed})`, verified ? "ok" : "error");
    res.json({ result, task, fileName, language: langName, model: modelUsed, verified });
  } catch (err: any) {
    const message = err?.message || "Document analysis failed.";
    addLog("system", message, "error");
    res.status(502).json({ error: message });
  }
});

// General Web Search endpoint (real public sources: DuckDuckGo + Wikipedia OpenSearch)
interface WebSearchResult {
  title: string;
  snippet: string;
  url: string;
  source: string;
}

async function performWebSearch(query: string, limit = 6): Promise<WebSearchResult[]> {
  const cleanQuery = query.trim().slice(0, 200);
  if (!cleanQuery) return [];
  const results: WebSearchResult[] = [];
  const seenUrls = new Set<string>();

  const pushUnique = (item: WebSearchResult) => {
    const u = item.url.trim();
    if (!u || (!u.startsWith("https://") && !u.startsWith("http://")) || seenUrls.has(u)) return;
    seenUrls.add(u);
    results.push(item);
  };

  // 1. DuckDuckGo Instant Answer API (free, no key)
  try {
    const ddgUrl = `https://api.duckduckgo.com/?q=${encodeURIComponent(cleanQuery)}&format=json&no_redirect=1&no_html=1&skip_disambig=1`;
    const r = await fetchWithTimeout(ddgUrl, 5000);
    if (r.ok) {
      const data = (await r.json()) as any;
      if (data?.AbstractText && data?.AbstractURL) {
        pushUnique({
          title: String(data.Heading || cleanQuery).trim(),
          snippet: String(data.AbstractText).trim().slice(0, 280),
          url: String(data.AbstractURL).trim(),
          source: String(data.AbstractSource || "DuckDuckGo").trim(),
        });
      }
      const related = Array.isArray(data?.RelatedTopics) ? data.RelatedTopics : [];
      for (const entry of related) {
        if (results.length >= limit) break;
        if (entry?.Text && entry?.FirstURL) {
          pushUnique({
            title: String(entry.Text).split(" - ")[0].trim().slice(0, 100),
            snippet: String(entry.Text).trim().slice(0, 240),
            url: String(entry.FirstURL).trim(),
            source: "DuckDuckGo",
          });
        }
      }
    }
  } catch {
    // continue to Wikipedia fallback
  }

  // 2. Wikipedia OpenSearch (English)
  if (results.length < limit) {
    try {
      const wikiUrl = `https://en.wikipedia.org/w/api.php?action=opensearch&search=${encodeURIComponent(cleanQuery)}&limit=${limit}&namespace=0&format=json`;
      const r = await fetchWithTimeout(wikiUrl, 5000);
      if (r.ok) {
        const data = (await r.json()) as any;
        const titles = Array.isArray(data?.[1]) ? data[1] : [];
        const snippets = Array.isArray(data?.[2]) ? data[2] : [];
        const urls = Array.isArray(data?.[3]) ? data[3] : [];
        for (let i = 0; i < titles.length && results.length < limit; i++) {
          pushUnique({
            title: String(titles[i] || "").trim(),
            snippet: String(snippets[i] || "").trim().slice(0, 240),
            url: String(urls[i] || "").trim(),
            source: "Wikipedia",
          });
        }
      }
    } catch {
      // ignore timeout
    }
  }

  return results.slice(0, limit);
}

app.post("/api/search", async (req: Request, res: Response) => {
  try {
    const query = String(req.body?.query || "").trim();
    const limit = Math.min(10, Math.max(1, Number(req.body?.limit || 6)));
    if (!query) {
      res.status(400).json({ error: "query is required." });
      return;
    }
    const results = await performWebSearch(query, limit);
    addLog("system", `Web search query="${query.slice(0, 60)}" results=${results.length}`, "info");
    res.json({
      ok: true,
      query,
      results,
      count: results.length,
      verified: results.length > 0,
    });
  } catch (err: any) {
    res.status(502).json({ ok: false, error: err?.message || "Web search failed." });
  }
});

// SSRF-safe Website Analysis endpoint
function isDisallowedHost(hostname: string): boolean {
  const h = hostname.trim().toLowerCase().replace(/^\[|\]$/g, "");
  if (!h || h === "localhost" || h.endsWith(".localhost") || h.endsWith(".local")) return true;
  if (h === "::1" || h === "0.0.0.0" || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80")) return true;
  const ipv4Match = h.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (ipv4Match) {
    const a = Number(ipv4Match[1]);
    const b = Number(ipv4Match[2]);
    if (a === 10 || a === 127 || a === 0) return true;
    if (a === 169 && b === 254) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
  }
  return false;
}

function stripHtmlToText(html: string): { title: string; text: string } {
  const titleMatch = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
  const title = decodeXml((titleMatch?.[1] || "").replace(/\s+/g, " ").trim()).slice(0, 140);
  const text = decodeXml(
    html
      .replace(/<script[\s\S]*?<\/script>/gi, " ")
      .replace(/<style[\s\S]*?<\/style>/gi, " ")
      .replace(/<[^>]+>/g, " ")
      .replace(/\s+/g, " ")
      .trim()
  ).slice(0, 8000);
  return { title, text };
}

app.post("/api/web/fetch-analyze", async (req: Request, res: Response) => {
  try {
    const rawUrl = String(req.body?.url || "").trim();
    const language = String(req.body?.language || "rn").trim().toLowerCase();
    let parsed: URL;
    try {
      parsed = new URL(rawUrl);
    } catch {
      res.status(400).json({ ok: false, error: "Invalid URL format." });
      return;
    }
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") {
      res.status(400).json({ ok: false, error: "Only http:// and https:// URLs are supported." });
      return;
    }
    if (isDisallowedHost(parsed.hostname)) {
      res.status(403).json({ ok: false, error: "Private or local network URLs are blocked for security." });
      return;
    }
    const resp = await fetchWithTimeout(parsed.toString(), 8000);
    if (!resp.ok) {
      res.status(502).json({ ok: false, error: `Website returned HTTP ${resp.status}.` });
      return;
    }
    const html = await resp.text();
    const { title, text } = stripHtmlToText(html);
    if (!text) {
      res.status(422).json({ ok: false, error: "Could not extract readable text from this page." });
      return;
    }
    const langName = resolveLanguageName(language, "Kirundi");
    let summary = text.slice(0, 1200);
    let verified = false;
    if (GEMINI_API_KEY) {
      const { data } = await callGeminiGenerateContent(resolveTextModel(undefined, false), {
        contents: [
          {
            role: "user",
            parts: [{ text: `Summarize this webpage clearly in ${langName} using short bullets, strictly grounded in the text below.\nTitle: ${title}\nURL: ${parsed.toString()}\nContent:\n${text}` }],
          },
        ],
        generationConfig: { maxOutputTokens: 900, temperature: 0.25 },
      });
      const aiSummary = extractGeminiText(data).trim();
      if (aiSummary.length >= 16) {
        summary = aiSummary;
        verified = true;
      }
    } else {
      verified = text.length >= 40;
    }
    addLog("system", `Website analyzed: ${parsed.hostname} (verified=${verified})`, verified ? "ok" : "info");
    res.json({ ok: true, url: parsed.toString(), title, summary, excerpt: text.slice(0, 400), verified });
  } catch (err: any) {
    res.status(502).json({ ok: false, error: err?.message || "Website analysis failed." });
  }
});

// Persistent Background Job Queue: PostgreSQL (DATABASE_URL) -> local SQLite (node:sqlite) -> JSON fallback
// Atomic claim locking prevents duplicate execution across restarts/workers.
const jobStore = new PersistentJobStore(DATA_DIR);

async function executeServerJob(jobId: string) {
  const job = await jobStore.tryClaimJob(jobId);
  if (!job) return;
  job.steps.push(`Attempt ${job.attempts}: Claimed by ${jobStore.workerId}`);
  await jobStore.saveJob(job);

  try {
    const langName = resolveLanguageName(job.language, "Kirundi");
    let sources: WebSearchResult[] = [];
    if (job.type === "web_research") {
      job.steps.push("Executing public web research");
      sources = await performWebSearch(job.prompt, 6);
    }

    if (!GEMINI_API_KEY) {
      if (sources.length > 0) {
        job.result = sources
          .map((s, idx) => `${idx + 1}. ${s.title} (${s.source})\n   ${s.snippet}\n   ${s.url}`)
          .join("\n\n");
        job.sources = sources;
        job.verified = true;
        job.status = "completed";
        job.steps.push("Verified web source results");
      } else {
        job.status = "failed";
        job.error = "GEMINI_API_KEY is not configured on this server and no public web hits were found.";
        job.steps.push("Failed: missing GEMINI_API_KEY");
      }
      job.lockedBy = "";
      job.lockedAt = null;
      job.finishedAt = new Date().toISOString();
      await jobStore.saveJob(job);
      return;
    }

    job.steps.push("Generating response with Gemini");
    const sourceBlock = sources.length
      ? `\n\nVerified Web Sources:\n${sources.map((s, i) => `[${i + 1}] ${s.title} (${s.source}) - ${s.url}\n${s.snippet}`).join("\n")}`
      : "";

    const promptText =
      job.type === "document_report"
        ? `Write a structured, concise, accurate report in ${langName} (sections: Summary, Key Points, Action Steps) for:\n${job.prompt}`
        : job.type === "plan"
        ? `Create a clear step-by-step execution plan with verification checkpoints in ${langName} for:\n${job.prompt}`
        : `Answer this research request clearly in ${langName}, grounded strictly in verified sources when present. Never invent links or statistics.\nRequest: ${job.prompt}${sourceBlock}`;

    const { data, modelUsed } = await callGeminiGenerateContent(resolveTextModel(undefined, true), {
      contents: [{ role: "user", parts: [{ text: promptText }] }],
      generationConfig: { maxOutputTokens: 1400, temperature: 0.25 },
    });
    const output = extractGeminiText(data).trim();
    const verified = output.length >= 16;
    job.sources = sources;
    job.result = output;
    job.verified = verified;
    job.status = verified ? "completed" : "failed";
    if (!verified) {
      job.error = `Model (${modelUsed}) returned an empty or too-short response.`;
      job.steps.push("Verification failed: empty/short output");
    } else {
      job.steps.push(`Verified output (${output.length} chars) & report ready`);
    }
    job.lockedBy = "";
    job.lockedAt = null;
    job.finishedAt = new Date().toISOString();
    addLog("autonomous", `Job ${job.id} (${job.type}, attempt ${job.attempts}) -> ${job.status} verified=${verified}`, verified ? "ok" : "error");
    await jobStore.saveJob(job);
  } catch (err: any) {
    const message = err?.message || "Background job failed.";
    job.error = message;
    job.verified = false;
    job.lockedBy = "";
    job.lockedAt = null;
    job.steps.push(`Attempt ${job.attempts} error: ${message.slice(0, 120)}`);
    if (job.attempts < job.maxAttempts) {
      job.status = "queued";
      job.steps.push("Retrying automatically...");
      await jobStore.saveJob(job);
      setTimeout(() => void executeServerJob(jobId), 2500).unref();
      return;
    }
    job.status = "failed";
    job.finishedAt = new Date().toISOString();
    addLog("autonomous", `Job ${job.id} failed after ${job.attempts} attempts: ${message}`, "error");
    await jobStore.saveJob(job);
  }
}

app.post("/api/jobs", async (req: Request, res: Response) => {
  try {
    const prompt = String(req.body?.prompt || "").trim().slice(0, 6000);
    const rawType = String(req.body?.type || "web_research").trim().toLowerCase();
    const language = String(req.body?.language || "rn").trim().toLowerCase();
    if (!prompt) {
      res.status(400).json({ error: "prompt is required." });
      return;
    }
    const type: ServerJobRecord["type"] =
      rawType === "document_report" || rawType === "plan" ? rawType : "web_research";
    const job = await jobStore.createJob({ type, prompt, language, maxAttempts: 2 });
    const diag = await jobStore.getDiagnostics();
    setImmediate(() => {
      void executeServerJob(job.id);
    });
    res.status(202).json({
      ok: true,
      storageBackend: diag.storageBackend,
      permanentPersistence: diag.permanentPersistence,
      job,
    });
  } catch (err: any) {
    res.status(500).json({ ok: false, error: err?.message || "Could not enqueue job." });
  }
});

app.get("/api/jobs", async (_req: Request, res: Response) => {
  try {
    const [jobs, diag] = await Promise.all([jobStore.listJobs(25), jobStore.getDiagnostics()]);
    res.json({
      ok: true,
      storageBackend: diag.storageBackend,
      permanentPersistence: diag.permanentPersistence,
      persistenceNote: diag.note,
      totalJobs: diag.totalJobs,
      queuedCount: diag.queuedCount,
      runningCount: diag.runningCount,
      failedCount: diag.failedCount,
      jobs,
    });
  } catch (err: any) {
    res.status(500).json({ ok: false, error: err?.message || "Could not list jobs." });
  }
});

app.get("/api/jobs/:id", async (req: Request, res: Response) => {
  try {
    const job = await jobStore.getJob(String(req.params.id || "").trim());
    if (!job) {
      res.status(404).json({ ok: false, error: "Job not found." });
      return;
    }
    res.json({ ok: true, job });
  } catch (err: any) {
    res.status(500).json({ ok: false, error: err?.message || "Could not fetch job." });
  }
});

app.post("/api/jobs/:id/retry", async (req: Request, res: Response) => {
  try {
    const job = await jobStore.getJob(String(req.params.id || "").trim());
    if (!job) {
      res.status(404).json({ ok: false, error: "Job not found." });
      return;
    }
    if (job.status === "running") {
      res.status(409).json({ ok: false, error: "Job is already running." });
      return;
    }
    job.status = "queued";
    job.error = "";
    job.lockedBy = "";
    job.lockedAt = null;
    job.maxAttempts = Math.max(job.maxAttempts, job.attempts + 1);
    job.steps.push("Manual retry requested");
    await jobStore.saveJob(job);
    setImmediate(() => void executeServerJob(job.id));
    res.status(202).json({ ok: true, job });
  } catch (err: any) {
    res.status(500).json({ ok: false, error: err?.message || "Could not retry job." });
  }
});

// High-accuracy AI Rock, Mineral & Gemstone Vision Identifier
app.post("/api/mineral/identify", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const imageBase64 = String(req.body?.imageBase64 || "").trim();
    const imageMimeType = String(req.body?.imageMimeType || "image/jpeg").trim();
    const notes = String(req.body?.notes || "").trim().slice(0, 600);
    const language = String(req.body?.language || "rn").trim().toLowerCase();
    if (!imageBase64) {
      res.status(400).json({ error: "imageBase64 is required for mineral identification." });
      return;
    }
    const langName =
      language === "en" ? "English" : language === "fr" ? "French" : language === "sw" ? "Swahili" : "Kirundi";
    const systemInstruction =
      "You are a rigorous field geologist, mineralogist, and gemologist specializing in East and Central African rocks, ores, and gemstones (including Burundi: cassiterite, coltan, quartz, gold, tourmaline, emerald/beryl, garnet, hematite, magnetite, basalt, granite, laterite, pyrite, calcite, malachite, talc, feldspar, mica, obsidian, amethyst, jasper, limestone). Never guess recklessly. Always distinguish look-alikes carefully, report honest confidence, and request a better photo or physical tests whenever visual evidence alone is insufficient.";
    const notesBlock = notes ? `\nOwner field notes: ${notes}` : "";
    const prompt = `Analyze the stone, rock, mineral, or gemstone in this photo with extreme scientific accuracy.${notesBlock}
Inspect color & zoning, luster, crystal habit, fracture/cleavage, transparency, matrix rock, and common look-alikes (Pyrite vs Gold, Quartz vs Diamond, Basalt vs Cassiterite/Coltan, Black glass vs Obsidian, Calcite vs Quartz, Malachite vs Chrysocolla).
Return ONLY valid JSON:
{
  "primaryName": "Exact English mineral/rock name",
  "scientificGroup": "Silicate / Oxide / Sulfide / Igneous / Metamorphic / Sedimentary",
  "chemicalFormula": "e.g. SiO2",
  "kirundiName": "Clear name in ${langName}",
  "confidencePercent": 0,
  "category": "Mineral | Gemstone | Metal Ore | Rock | Glass/Synthetic | Unclear",
  "summaryKirundi": "Clear 2-4 sentence explanation in ${langName}.",
  "visibleTraits": ["trait 1 in ${langName}", "trait 2", "trait 3"],
  "alternatives": [{"name": "Look-alike", "whySimilar": "reason in ${langName}", "howToDistinguish": "exact test in ${langName}"}],
  "verificationTests": ["Safe home test in ${langName} (no dangerous acids)"],
  "estimatedUseOrValue": "Honest use/value note in ${langName}",
  "uncertaintyNote": "Honest warning about photo limits and when lab XRF/gemologist testing is needed in ${langName}",
  "imageRetakeNeeded": false
}`;

    const cleanB64 = imageBase64.replace(/^data:[^;]+;base64,/, "");
    const activeModel = resolveTextModel(req.body?.model, true);
    const { data, modelUsed } = await callGeminiGenerateContent(
      activeModel,
      {
        systemInstruction: { parts: [{ text: systemInstruction }] },
        contents: [
          {
            role: "user",
            parts: [
              { inlineData: { mimeType: imageMimeType, data: cleanB64 } },
              { text: prompt },
            ],
          },
        ],
        generationConfig: {
          maxOutputTokens: 1600,
          temperature: 0.15,
          responseMimeType: "application/json",
        },
      },
      false,
      25000
    );
    const rawText = extractGeminiText(data);
    let identification: any = null;
    try {
      identification = JSON.parse(rawText);
    } catch {
      const s = rawText.indexOf("{");
      const e = rawText.lastIndexOf("}");
      if (s >= 0 && e > s) {
        identification = JSON.parse(rawText.slice(s, e + 1));
      }
    }
    if (!identification) {
      res.status(502).json({ error: "Model did not return valid JSON identification." });
      return;
    }
    addLog("system", `Mineral identified: ${identification.primaryName} (${identification.confidencePercent}%) via ${modelUsed}`, "ok");
    res.json({ identification, model: modelUsed });
  } catch (err: any) {
    const message = err?.message || "Mineral identification failed.";
    addLog("system", message, "error");
    res.status(502).json({ error: message });
  }
});

// Autonomous Task Planner & Truthful Verification Contract
app.post("/api/agent/plan", async (req: Request, res: Response) => {
  try {
    const goal = String(req.body?.goal || "").trim().slice(0, 2000);
    const language = resolveLanguageName(req.body?.language, "Kirundi");
    if (!goal) {
      res.status(400).json({ error: "goal is required." });
      return;
    }

    const sensitiveRe = /\b(pay|payment|transfer|money|bank|delete|remove|erase|publish|post to|broadcast|password|secret|pin|kugura|amafaranga|siba|tangaza)\b/i;
    const requiresAuthDefault = sensitiveRe.test(goal);

    if (!GEMINI_API_KEY) {
      const steps = [
        {
          id: "step_1",
          title: "Understand goal and verify permissions",
          status: "completed",
          requiresAuthorization: false,
          service: "local_agent",
        },
        {
          id: "step_2",
          title: goal.slice(0, 100),
          status: requiresAuthDefault ? "requires_authorization" : "pending",
          requiresAuthorization: requiresAuthDefault,
          service: requiresAuthDefault ? "owner_approval" : "android_or_backend",
        },
      ];
      res.json({
        goal,
        language,
        status: requiresAuthDefault ? "requires_authorization" : "pending",
        steps,
        note: "GEMINI_API_KEY is not set; generated deterministic plan.",
      });
      return;
    }

    const prompt = `Break this user instruction into 2-6 concrete, safe, executable steps.
Reply strictly with raw JSON (no markdown fences):
{"summary": string, "steps": [{"id": string, "title": string, "service": "android"|"web"|"social"|"messaging"|"ai"|"security", "requiresAuthorization": boolean, "reason": string}]}.
Mark "requiresAuthorization": true ONLY for sensitive actions (financial transactions, deleting user data, publishing social posts, mass messages, or security changes).
Language for titles/summary: ${language}.
Instruction: ${goal}`;

    const { data, modelUsed } = await callGeminiGenerateContent(resolveTextModel(req.body?.model, true), {
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      generationConfig: { responseMimeType: "application/json", maxOutputTokens: 900, temperature: 0.2 },
    });
    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    const parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};
    const steps = (Array.isArray(parsed.steps) ? parsed.steps : []).slice(0, 8).map((s: any, idx: number) => ({
      id: String(s?.id || `step_${idx + 1}`),
      title: String(s?.title || "").slice(0, 160),
      service: String(s?.service || "ai"),
      requiresAuthorization: Boolean(s?.requiresAuthorization) || sensitiveRe.test(String(s?.title || "")),
      status: Boolean(s?.requiresAuthorization) ? "requires_authorization" : "pending",
      reason: String(s?.reason || "").slice(0, 180),
    }));

    addLog("autonomous", `Planned ${steps.length} steps for "${goal.slice(0, 48)}" (${modelUsed})`, "ok");
    res.json({
      goal,
      summary: String(parsed.summary || ""),
      model: modelUsed,
      status: steps.some((s: any) => s.requiresAuthorization) ? "requires_authorization" : "pending",
      steps,
    });
  } catch (err: any) {
    const message = err?.message || "Agent planning failed.";
    addLog("autonomous", message, "error");
    res.status(502).json({ error: message });
  }
});

// Truthful Multi-Platform Social Publishing Orchestrator (never fabricates unconfirmed posts!)
app.post("/api/social/publish", requireAdminAuth, async (req: Request, res: Response) => {
  try {
    const {
      message = "",
      imageUrl = "",
      videoUrl = "",
      link = "",
      platforms = ["facebook", "instagram", "x", "youtube", "linkedin"],
      ownerApproved = false,
    } = req.body || {};

    const cleanMessage = String(message || "").trim();
    if (!cleanMessage && !imageUrl && !videoUrl && !link) {
      res.status(400).json({ ok: false, error: "message, imageUrl, videoUrl, or link is required." });
      return;
    }

    const requested = (Array.isArray(platforms) ? platforms : ["facebook"])
      .map((p: any) => String(p || "").trim().toLowerCase())
      .filter(Boolean);

    if (!ownerApproved) {
      res.json({
        ok: false,
        status: "requires_authorization",
        message: "Publishing to social media requires explicit owner authorization.",
        results: requested.map((platform: string) => ({
          platform,
          status: "requires_authorization",
          detail: "Confirm publish action before sending to live social platforms.",
        })),
      });
      return;
    }

    const results: Array<{ platform: string; status: "completed" | "failed" | "requires_authorization"; postId?: string; detail: string }> = [];

    for (const platform of requested) {
      if (platform === "facebook") {
        if (!FB_PAGE_ID || !FB_ACCESS_TOKEN) {
          results.push({
            platform: "facebook",
            status: "requires_authorization",
            detail: "FB_PAGE_ID and FB_ACCESS_TOKEN are not configured on Render.",
          });
          continue;
        }
        try {
          const endpoint = videoUrl
            ? `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/videos`
            : imageUrl
            ? `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/photos`
            : `https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(FB_PAGE_ID)}/feed`;
          const params = new URLSearchParams();
          params.set("access_token", FB_ACCESS_TOKEN);
          if (videoUrl) {
            params.set("file_url", String(videoUrl));
            if (cleanMessage) params.set("description", cleanMessage);
          } else if (imageUrl) {
            params.set("url", String(imageUrl));
            if (cleanMessage) params.set("caption", cleanMessage);
          } else {
            if (cleanMessage) params.set("message", cleanMessage);
            if (link) params.set("link", String(link));
          }
          const r = await fetch(endpoint, { method: "POST", body: params });
          const data = (await r.json()) as any;
          if (!r.ok || data?.error) {
            throw new Error(data?.error?.message || `Facebook HTTP ${r.status}`);
          }
          const postId = String(data.id || data.post_id || "");
          state.totalSocialPosts += 1;
          results.push({ platform: "facebook", status: "completed", postId, detail: `Published to Facebook Page (id=${postId}).` });
        } catch (err: any) {
          results.push({ platform: "facebook", status: "failed", detail: err?.message || "Facebook publish failed." });
        }
      } else if (platform === "instagram") {
        if (!IG_USER_ID || !FB_ACCESS_TOKEN) {
          results.push({
            platform: "instagram",
            status: "requires_authorization",
            detail: "IG_USER_ID and FB_ACCESS_TOKEN are required for Instagram Business API publishing.",
          });
          continue;
        }
        if (!imageUrl && !videoUrl) {
          results.push({
            platform: "instagram",
            status: "failed",
            detail: "Instagram Graph API requires a public HTTPS imageUrl or videoUrl.",
          });
          continue;
        }
        try {
          const createParams = new URLSearchParams();
          createParams.set("access_token", FB_ACCESS_TOKEN);
          if (videoUrl) {
            createParams.set("media_type", "REELS");
            createParams.set("video_url", String(videoUrl));
          } else {
            createParams.set("image_url", String(imageUrl));
          }
          if (cleanMessage) createParams.set("caption", cleanMessage);
          const createRes = await fetch(`https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(IG_USER_ID)}/media`, {
            method: "POST",
            body: createParams,
          });
          const createData = (await createRes.json()) as any;
          if (!createRes.ok || createData?.error || !createData?.id) {
            throw new Error(createData?.error?.message || `Instagram container HTTP ${createRes.status}`);
          }
          const pubParams = new URLSearchParams();
          pubParams.set("access_token", FB_ACCESS_TOKEN);
          pubParams.set("creation_id", String(createData.id));
          const pubRes = await fetch(`https://graph.facebook.com/${FB_GRAPH_VERSION}/${encodeURIComponent(IG_USER_ID)}/media_publish`, {
            method: "POST",
            body: pubParams,
          });
          const pubData = (await pubRes.json()) as any;
          if (!pubRes.ok || pubData?.error) {
            throw new Error(pubData?.error?.message || `Instagram publish HTTP ${pubRes.status}`);
          }
          const postId = String(pubData.id || "");
          state.totalSocialPosts += 1;
          results.push({ platform: "instagram", status: "completed", postId, detail: `Published to Instagram (id=${postId}).` });
        } catch (err: any) {
          results.push({ platform: "instagram", status: "failed", detail: err?.message || "Instagram publish failed." });
        }
      } else {
        results.push({
          platform,
          status: "requires_authorization",
          detail: `${platform} OAuth API credentials are not configured on this Render backend.`,
        });
      }
    }

    const succeeded = results.filter((r) => r.status === "completed").length;
    const failed = results.filter((r) => r.status === "failed").length;
    const overallStatus =
      succeeded === results.length
        ? "completed"
        : succeeded > 0
        ? "partial"
        : failed > 0
        ? "failed"
        : "requires_authorization";

    addLog("social", `Multi-publish status=${overallStatus} (ok=${succeeded}, failed=${failed}, total=${results.length})`, failed > 0 ? "error" : "ok");
    res.json({ ok: succeeded > 0, status: overallStatus, succeeded, failed, total: results.length, results });
  } catch (err: any) {
    const message = err?.message || "Multi-platform publish failed.";
    addLog("social", message, "error");
    res.status(502).json({ ok: false, status: "failed", error: message });
  }
});

// 5-second audio song identification endpoint (Shazam-style via multimodal Gemini audio)
app.post("/api/music/identify", async (req: Request, res: Response) => {
  if (!requireGeminiKey(res)) return;
  try {
    const audioBase64 = String(req.body?.audioBase64 || "").trim().replace(/^data:[^;]+;base64,/, "");
    const rawMime = String(req.body?.mimeType || "audio/mp4").trim().toLowerCase();
    const mimeType = ["audio/mp4", "audio/m4a", "audio/aac", "audio/3gpp", "audio/wav", "audio/mpeg", "audio/ogg"].includes(rawMime)
      ? (rawMime === "audio/m4a" ? "audio/mp4" : rawMime)
      : "audio/mp4";
    const language = resolveLanguageName(req.body?.language, "Kirundi");

    if (!audioBase64) {
      res.status(400).json({ found: false, error: "audioBase64 is required." });
      return;
    }
    if (audioBase64.length > 3_500_000) {
      res.status(413).json({ found: false, error: "Audio clip is too large. Please record 5 seconds." });
      return;
    }

    const prompt = [
      "Listen carefully to this short (~5 second) audio recording of music playing nearby.",
      "Identify the exact song ONLY if you genuinely recognize its melody, voice, or audible lyrics.",
      "DO NOT invent or fabricate a song title if the audio is silent, too noisy, spoken conversation, or unrecognizable.",
      `Write the 'summary' field in ${language}.`,
      "Return ONLY raw JSON (no markdown fences) with these exact fields:",
      `{"found": boolean, "title": string, "artist": string, "confidence": "high"|"medium"|"low", "lyricsHint": string, "summary": string, "youtubeQuery": string}`,
    ].join("\n");

    const activeModel = resolveTextModel(req.body?.model, false);
    const { data, modelUsed } = await callGeminiGenerateContent(activeModel, {
      contents: [
        {
          role: "user",
          parts: [
            { text: prompt },
            { inlineData: { mimeType, data: audioBase64 } },
          ],
        },
      ],
      generationConfig: {
        maxOutputTokens: 500,
        temperature: 0.1,
        responseMimeType: "application/json",
      },
    });

    const rawText = extractGeminiText(data);
    const start = rawText.indexOf("{");
    const end = rawText.lastIndexOf("}");
    let parsed: any = {};
    try {
      parsed = start !== -1 && end > start ? JSON.parse(rawText.slice(start, end + 1)) : {};
    } catch {
      parsed = {};
    }
    const found = Boolean(parsed?.found) && Boolean(String(parsed?.title || "").trim());
    const title = String(parsed?.title || "").trim();
    const artist = String(parsed?.artist || "").trim();
    const confidence = ["high", "medium", "low"].includes(String(parsed?.confidence || "").toLowerCase())
      ? String(parsed.confidence).toLowerCase()
      : "low";
    const lyricsHint = String(parsed?.lyricsHint || "").trim();
    const summary = String(parsed?.summary || "").trim() ||
      (found ? `${title}${artist ? ` — ${artist}` : ""}` : "Nta ruririmbo rushoboye kumenyekana muri ako kajwi.");
    const youtubeQuery = String(parsed?.youtubeQuery || "").trim() ||
      (found ? [title, artist].filter(Boolean).join(" ") : "");

    addLog("system", `Music identify found=${found} title="${title}" model=${modelUsed}`, found ? "ok" : "info");
    res.json({ found, title, artist, confidence, lyricsHint, summary, youtubeQuery, model: modelUsed });
  } catch (err: any) {
    const message = err?.message || "Song identification failed.";
    addLog("system", message, "error");
    res.status(502).json({ found: false, error: message });
  }
});

// Consent-based live location-share link system for WhatsApp calls (2-hour TTL, expiring random token)
type LocationShareRecord = {
  caller: string;
  lat?: number;
  lng?: number;
  accuracy?: number;
  createdAt: number;
  updatedAt?: number;
  expiresAt: number;
};

const LOCATION_SHARE_TTL_MS = 2 * 60 * 60 * 1000;
const LOCATION_SHARE_MAX_RECORDS = 500;
const LOCATION_TOKEN_RE = /^[A-Za-z0-9_-]{16,48}$/;
const locationShares = new Map<string, LocationShareRecord>();

function pruneLocationShares() {
  const now = Date.now();
  for (const [k, v] of locationShares.entries()) {
    if (v.expiresAt <= now) locationShares.delete(k);
  }
  while (locationShares.size > LOCATION_SHARE_MAX_RECORDS) {
    const oldestKey = locationShares.keys().next().value;
    if (!oldestKey) break;
    locationShares.delete(oldestKey);
  }
}

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

app.post("/api/location-share/create", (req: Request, res: Response) => {
  pruneLocationShares();
  const caller = String(req.body?.callerName || "Contact").trim().slice(0, 60) || "Contact";
  const token = crypto.randomBytes(18).toString("base64url");
  const now = Date.now();
  const expiresAt = now + LOCATION_SHARE_TTL_MS;
  locationShares.set(token, { caller, createdAt: now, expiresAt });

  const forwardedHost = String(req.get("x-forwarded-host") || req.get("host") || "").split(",")[0].trim();
  const safeHost = /^[A-Za-z0-9.:-]+$/.test(forwardedHost) ? forwardedHost : `localhost:${PORT}`;
  const protoHeader = String(req.get("x-forwarded-proto") || req.protocol || "https").split(",")[0].trim().toLowerCase();
  const scheme = protoHeader === "http" && safeHost.startsWith("localhost") ? "http" : "https";
  const url = `${scheme}://${safeHost}/loc/${encodeURIComponent(token)}`;

  addLog("system", `Location share link created for "${caller}"`, "info");
  res.json({ token, url, expiresAt, caller });
});

app.get("/api/location-share/:token", (req: Request, res: Response) => {
  pruneLocationShares();
  const token = String(req.params.token || "");
  if (!LOCATION_TOKEN_RE.test(token)) {
    res.status(400).json({ found: false, error: "Invalid token." });
    return;
  }
  const rec = locationShares.get(token);
  if (!rec) {
    res.status(404).json({ found: false, error: "Link expired or not found." });
    return;
  }
  const shared = typeof rec.lat === "number" && typeof rec.lng === "number";
  res.json({
    found: true,
    shared,
    caller: rec.caller,
    lat: rec.lat ?? null,
    lng: rec.lng ?? null,
    accuracy: rec.accuracy ?? null,
    updatedAt: rec.updatedAt ?? null,
    expiresAt: rec.expiresAt,
  });
});

app.post("/api/location-share/:token", (req: Request, res: Response) => {
  pruneLocationShares();
  const token = String(req.params.token || "");
  if (!LOCATION_TOKEN_RE.test(token)) {
    res.status(400).json({ ok: false, error: "Invalid token." });
    return;
  }
  const rec = locationShares.get(token);
  if (!rec) {
    res.status(404).json({ ok: false, error: "Link expired or not found." });
    return;
  }
  const lat = Number(req.body?.lat);
  const lng = Number(req.body?.lng);
  const rawAcc = req.body?.accuracy;
  const accuracy = rawAcc === undefined || rawAcc === null ? undefined : Number(rawAcc);

  if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    res.status(400).json({ ok: false, error: "Valid lat and lng coordinates are required." });
    return;
  }
  if (accuracy !== undefined && (!Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100000)) {
    res.status(400).json({ ok: false, error: "Invalid accuracy value." });
    return;
  }

  rec.lat = lat;
  rec.lng = lng;
  rec.accuracy = accuracy;
  rec.updatedAt = Date.now();
  locationShares.set(token, rec);
  addLog("system", `Location shared via link for "${rec.caller}"`, "ok");
  res.json({ ok: true, lat, lng, accuracy: accuracy ?? null, updatedAt: rec.updatedAt });
});

app.get("/loc/:token", (req: Request, res: Response) => {
  pruneLocationShares();
  const token = String(req.params.token || "");
  if (!LOCATION_TOKEN_RE.test(token) || !locationShares.has(token)) {
    res.status(404).type("html").send(`<!doctype html>
<html lang="rn"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Link yararangiye</title>
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#041336;color:#fff;font-family:sans-serif;padding:24px;text-align:center}.card{background:#0B245B;border:1.5px solid #FFD54F;border-radius:20px;padding:28px;max-width:360px}</style>
</head><body><div class="card"><h2>Link yararangiye</h2><p>Iyi link yo gusangira aho uri ntigikora canke yararangiye. Saba uwaguhamagaye akurungikire nshasha.</p></div></body></html>`);
    return;
  }
  const rec = locationShares.get(token)!;
  const safeCaller = escapeHtml(rec.caller);
  const safeTokenJson = JSON.stringify(token);
  res.type("html").send(`<!doctype html>
<html lang="rn">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1" />
  <title>Sangira Aho Uri · Dolphin Map</title>
  <style>
    * { box-sizing: border-box; }
    body {
      margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
      background: linear-gradient(160deg, #0B3DB8 0%, #041336 100%);
      color: #fff; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; padding: 20px;
    }
    .card {
      width: 100%; max-width: 380px; background: rgba(6,25,69,0.94);
      border: 2px solid #FFD54F; border-radius: 22px; padding: 26px 22px; text-align: center;
      box-shadow: 0 18px 40px rgba(0,0,0,0.45);
    }
    .icon { font-size: 46px; margin-bottom: 8px; }
    h1 { margin: 0 0 8px; font-size: 21px; color: #FFD54F; }
    p { margin: 0 0 18px; font-size: 14px; line-height: 1.5; color: #E2E8F0; }
    button {
      width: 100%; padding: 15px 18px; border: 0; border-radius: 14px;
      background: #FFD54F; color: #041336; font-size: 16px; font-weight: 800;
      cursor: pointer; box-shadow: 0 6px 16px rgba(255,213,79,0.35);
    }
    button:disabled { opacity: 0.65; }
    #status { margin-top: 16px; font-size: 14px; min-height: 22px; color: #7DD3FC; }
    #mapLink {
      display: none; margin-top: 14px; padding: 12px 14px; border-radius: 12px;
      background: #2B7BF7; color: #fff; text-decoration: none; font-weight: 700;
    }
    .note { margin-top: 16px; font-size: 11.5px; color: #94A3B8; }
  </style>
</head>
<body>
  <div class="card">
    <div class="icon">📍</div>
    <h1>Sangira aho uri</h1>
    <p>Mwiriwe <strong>${safeCaller}</strong>, fyonda akabuto hepfo kugira usangire aho uri ubu kuri <strong>Dolphin Map (Satellite)</strong> hamwe n'uwaguhamagaye.</p>
    <button id="shareBtn" type="button">Sangira aho ndi ubu</button>
    <div id="status"></div>
    <a id="mapLink" target="_blank" rel="noopener noreferrer">Fungura kuri Google Maps Satellite</a>
    <div class="note">Uburenganzira bwa GPS burasabwa ku mutekano wawe. Nta makuru afatwa utabyemeye.</div>
  </div>
  <script>
    (function () {
      var token = ${safeTokenJson};
      var btn = document.getElementById("shareBtn");
      var statusEl = document.getElementById("status");
      var mapLink = document.getElementById("mapLink");

      btn.addEventListener("click", function () {
        if (!navigator.geolocation) {
          statusEl.textContent = "Telefone yawe ntishigikiye GPS muri browser.";
          statusEl.style.color = "#FCA5A5";
          return;
        }
        btn.disabled = true;
        statusEl.style.color = "#FFD54F";
        statusEl.textContent = "Ndi kurondera aho uri (GPS)...";

        navigator.geolocation.getCurrentPosition(
          function (pos) {
            var lat = pos.coords.latitude;
            var lng = pos.coords.longitude;
            var acc = Math.round(pos.coords.accuracy || 0);
            fetch("/api/location-share/" + encodeURIComponent(token), {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({ lat: lat, lng: lng, accuracy: acc })
            })
              .then(function (r) { return r.json().then(function (d) { return { ok: r.ok, d: d }; }); })
              .then(function (res) {
                if (!res.ok || !res.d.ok) {
                  throw new Error(res.d.error || "Ntivyashoboye kurungikwa.");
                }
                statusEl.style.color = "#34D399";
                statusEl.textContent = "Vyemewe! Aho uri harungitswe kuri Dolphin Map (±" + acc + "m).";
                btn.textContent = "Subiramwo usangire";
                btn.disabled = false;
                mapLink.href = "https://www.google.com/maps/@" + lat.toFixed(6) + "," + lng.toFixed(6) + ",16z/data=!3m1!1e3";
                mapLink.style.display = "block";
              })
              .catch(function (err) {
                statusEl.style.color = "#FCA5A5";
                statusEl.textContent = err && err.message ? err.message : "Ikibazo mu kurungika GPS.";
                btn.disabled = false;
              });
          },
          function (err) {
            statusEl.style.color = "#FCA5A5";
            statusEl.textContent = err.code === 1
              ? "Wanze uburenganzira bwa GPS. Emera Location kugira usangire."
              : "Ntivyashoboye kubona GPS ubu. Cama Location hama ugerageze.";
            btn.disabled = false;
          },
          { enableHighAccuracy: true, timeout: 15000, maximumAge: 5000 }
        );
      });
    })();
  </script>
</body>
</html>`);
});

// Global JSON error handler (e.g. invalid JSON body or payload too large)
app.use((err: any, _req: Request, res: Response, _next: NextFunction) => {
  console.error("Unhandled Express error:", err?.message || err);
  res.status(Number(err?.status) || 500).json({
    error: err?.message || "Internal server error",
  });
});

// Bind HTTP server to 0.0.0.0:$PORT immediately BEFORE any non-essential disk I/O
const server = http.createServer(app);
server.keepAliveTimeout = 120_000;
server.headersTimeout = 121_000;

server.on("error", (err: NodeJS.ErrnoException) => {
  console.error(`HTTP server failed to bind ${HOST}:${PORT}:`, err.message);
  process.exit(1);
});

server.listen(PORT, HOST, () => {
  console.log(`DOLPHIN AI 10 (ROG) backend listening on http://${HOST}:${PORT} (autonomous=${state.autonomousMode})`);
  addLog("system", `DOLPHIN AI 10 (ROG) backend booted on ${HOST}:${PORT} (Autonomous=${state.autonomousMode})`, "info");
  void jobStore
    .init()
    .then((resumableIds) => {
      return jobStore.getDiagnostics().then((diag) => {
        console.log(`Job store ready: backend=${diag.storageBackend}, permanent=${diag.permanentPersistence}, recovered=${resumableIds.length}`);
        for (const id of resumableIds) {
          setImmediate(() => void executeServerJob(id));
        }
      });
    })
    .catch((err) => {
      console.error("Failed initializing PersistentJobStore:", err);
    });
});

function gracefulShutdown(signal: string) {
  console.log(`Received ${signal} — flushing state and closing server cleanly`);
  server.close(() => {
    void Promise.all([flushStateToDisk(), jobStore.close()]).finally(() => process.exit(0));
  });
  setTimeout(() => process.exit(0), 5_000).unref();
}

process.on("SIGTERM", () => gracefulShutdown("SIGTERM"));
process.on("SIGINT", () => gracefulShutdown("SIGINT"));
