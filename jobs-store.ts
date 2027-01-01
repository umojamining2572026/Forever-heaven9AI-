import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

export type ServerJobType = "web_research" | "document_report" | "plan";
export type ServerJobStatus = "queued" | "running" | "completed" | "failed";

export interface JobSourceItem {
  title: string;
  url: string;
  snippet: string;
  source: string;
}

export interface ServerJobRecord {
  id: string;
  type: ServerJobType;
  prompt: string;
  language: string;
  status: ServerJobStatus;
  attempts: number;
  maxAttempts: number;
  steps: string[];
  result: string;
  sources: JobSourceItem[];
  verified: boolean;
  error: string;
  lockedBy: string;
  lockedAt: string | null;
  createdAt: string;
  updatedAt: string;
  finishedAt: string | null;
}

export type JobStorageBackend = "postgresql" | "sqlite_local" | "json_ephemeral";

export interface JobStoreDiagnostics {
  storageBackend: JobStorageBackend;
  permanentPersistence: boolean;
  note: string;
  totalJobs: number;
  queuedCount: number;
  runningCount: number;
  failedCount: number;
}

const MAX_RETAINED_JOBS = 200;
const STALE_LOCK_MS = 2 * 60 * 1000;
const WORKER_ID = `worker_${process.pid}_${crypto.randomBytes(4).toString("hex")}`;

function normalizeType(raw: unknown): ServerJobType {
  const s = String(raw || "").trim().toLowerCase();
  if (s === "document_report" || s === "plan") return s;
  return "web_research";
}

function normalizeStatus(raw: unknown): ServerJobStatus {
  const s = String(raw || "").trim().toLowerCase();
  if (s === "completed" || s === "failed" || s === "running") return s;
  return "queued";
}

function safeParseArray<T>(raw: unknown): T[] {
  if (Array.isArray(raw)) return raw as T[];
  if (typeof raw !== "string" || !raw.trim()) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as T[]) : [];
  } catch {
    return [];
  }
}

function rowToJob(row: Record<string, any>): ServerJobRecord {
  const now = new Date().toISOString();
  return {
    id: String(row.id || ""),
    type: normalizeType(row.type),
    prompt: String(row.prompt || ""),
    language: String(row.language || "rn"),
    status: normalizeStatus(row.status),
    attempts: Number(row.attempts || 0),
    maxAttempts: Math.max(1, Number(row.max_attempts ?? row.maxAttempts ?? 2)),
    steps: safeParseArray<string>(row.steps_json ?? row.steps).map(String),
    result: String(row.result || ""),
    sources: safeParseArray<JobSourceItem>(row.sources_json ?? row.sources),
    verified: Boolean(row.verified),
    error: String(row.error || ""),
    lockedBy: String(row.locked_by ?? row.lockedBy ?? ""),
    lockedAt: row.locked_at || row.lockedAt ? String(row.locked_at || row.lockedAt) : null,
    createdAt: String(row.created_at ?? row.createdAt ?? now),
    updatedAt: String(row.updated_at ?? row.updatedAt ?? now),
    finishedAt: row.finished_at || row.finishedAt ? String(row.finished_at || row.finishedAt) : null,
  };
}

function loadLegacyJsonJobs(jsonFile: string): ServerJobRecord[] {
  try {
    if (!fs.existsSync(jsonFile)) return [];
    const parsed = JSON.parse(fs.readFileSync(jsonFile, "utf8"));
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter((item) => item && typeof item.id === "string" && item.id.trim().length > 0)
      .slice(-MAX_RETAINED_JOBS)
      .map((item) => rowToJob(item));
  } catch {
    return [];
  }
}

/**
 * Reliable persistent job queue store for DOLPHIN AI 10:
 *  1. PostgreSQL via DATABASE_URL (recommended permanent storage on Render)
 *  2. Local SQLite via built-in node:sqlite (structured local persistence; ephemeral on Render Free unless disk mounted)
 *  3. Atomic JSON fallback (only if neither PostgreSQL nor node:sqlite is available)
 *
 * Supports atomic claim locking to prevent duplicate execution, safe startup recovery
 * of interrupted running jobs, automatic migration from legacy data/dolphin-jobs.json,
 * and honest persistence reporting.
 */
export class PersistentJobStore {
  private readonly dataDir: string;
  private readonly legacyJsonFile: string;
  private readonly sqliteFile: string;
  private readonly databaseUrl: string;
  private readonly persistentDiskMounted: boolean;

  private backend: JobStorageBackend = "json_ephemeral";
  private pgPool: any = null;
  private sqliteDb: any = null;
  private memoryFallback = new Map<string, ServerJobRecord>();
  private initialized = false;
  private persistInFlight = false;
  private persistQueued = false;

  constructor(dataDir: string) {
    this.dataDir = dataDir;
    this.legacyJsonFile = path.join(dataDir, "dolphin-jobs.json");
    this.sqliteFile = path.join(dataDir, "dolphin-jobs.sqlite");
    this.databaseUrl = String(process.env.DATABASE_URL || "").trim();
    this.persistentDiskMounted = String(process.env.RENDER_PERSISTENT_DISK || "").trim().toLowerCase() === "true";
  }

  get workerId(): string {
    return WORKER_ID;
  }

  async init(): Promise<string[]> {
    if (this.initialized) return [];
    await fs.promises.mkdir(this.dataDir, { recursive: true });
    const legacyJobs = loadLegacyJsonJobs(this.legacyJsonFile);

    // 1. Try PostgreSQL when DATABASE_URL is configured (permanent Render storage)
    if (this.databaseUrl) {
      try {
        const pgModule: any = await import("pg");
        const PoolCtor = pgModule.Pool || pgModule.default?.Pool;
        if (!PoolCtor) throw new Error("pg.Pool constructor not available");
        const useSsl =
          !this.databaseUrl.includes("localhost") &&
          !this.databaseUrl.includes("127.0.0.1") &&
          !this.databaseUrl.includes("sslmode=disable");
        const pool = new PoolCtor({
          connectionString: this.databaseUrl,
          ssl: useSsl ? { rejectUnauthorized: false } : undefined,
          max: 5,
          idleTimeoutMillis: 30_000,
        });
        await pool.query(`
          CREATE TABLE IF NOT EXISTS dolphin_jobs (
            id TEXT PRIMARY KEY,
            type TEXT NOT NULL,
            prompt TEXT NOT NULL,
            language TEXT NOT NULL DEFAULT 'rn',
            status TEXT NOT NULL DEFAULT 'queued',
            attempts INTEGER NOT NULL DEFAULT 0,
            max_attempts INTEGER NOT NULL DEFAULT 2,
            steps_json TEXT NOT NULL DEFAULT '[]',
            result TEXT NOT NULL DEFAULT '',
            sources_json TEXT NOT NULL DEFAULT '[]',
            verified BOOLEAN NOT NULL DEFAULT FALSE,
            error TEXT NOT NULL DEFAULT '',
            locked_by TEXT NOT NULL DEFAULT '',
            locked_at TIMESTAMPTZ NULL,
            created_at TIMESTAMPTZ NOT NULL,
            updated_at TIMESTAMPTZ NOT NULL,
            finished_at TIMESTAMPTZ NULL
          );
          CREATE INDEX IF NOT EXISTS idx_dolphin_jobs_status ON dolphin_jobs (status, created_at);
        `);
        this.pgPool = pool;
        this.backend = "postgresql";
        this.initialized = true;

        // One-time safe import of legacy JSON jobs without overwriting existing DB records
        for (const job of legacyJobs) {
          await this.pgPool.query(
            `INSERT INTO dolphin_jobs (
              id, type, prompt, language, status, attempts, max_attempts,
              steps_json, result, sources_json, verified, error, locked_by,
              locked_at, created_at, updated_at, finished_at
            ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17)
            ON CONFLICT (id) DO NOTHING`,
            [
              job.id, job.type, job.prompt, job.language, job.status,
              job.attempts, job.maxAttempts, JSON.stringify(job.steps),
              job.result, JSON.stringify(job.sources), job.verified, job.error,
              job.lockedBy, job.lockedAt, job.createdAt, job.updatedAt, job.finishedAt,
            ]
          );
        }
        return await this.recoverInterruptedJobs();
      } catch (err: any) {
        console.warn("PostgreSQL init failed, falling back to local SQLite:", err?.message || err);
      }
    }

    // 2. Try built-in node:sqlite (Node 22+)
    try {
      const sqliteMod: any = await import("node:sqlite");
      const DatabaseSync = sqliteMod.DatabaseSync;
      if (typeof DatabaseSync === "function") {
        const db = new DatabaseSync(this.sqliteFile);
        db.exec(`
          PRAGMA journal_mode = WAL;
          CREATE TABLE IF NOT EXISTS dolphin_jobs (
            id TEXT PRIMARY KEY,
            type TEXT NOT NULL,
            prompt TEXT NOT NULL,
            language TEXT NOT NULL DEFAULT 'rn',
            status TEXT NOT NULL DEFAULT 'queued',
            attempts INTEGER NOT NULL DEFAULT 0,
            max_attempts INTEGER NOT NULL DEFAULT 2,
            steps_json TEXT NOT NULL DEFAULT '[]',
            result TEXT NOT NULL DEFAULT '',
            sources_json TEXT NOT NULL DEFAULT '[]',
            verified INTEGER NOT NULL DEFAULT 0,
            error TEXT NOT NULL DEFAULT '',
            locked_by TEXT NOT NULL DEFAULT '',
            locked_at TEXT NULL,
            created_at TEXT NOT NULL,
            updated_at TEXT NOT NULL,
            finished_at TEXT NULL
          );
          CREATE INDEX IF NOT EXISTS idx_dolphin_jobs_status ON dolphin_jobs (status, created_at);
        `);
        this.sqliteDb = db;
        this.backend = "sqlite_local";
        this.initialized = true;

        const insertStmt = db.prepare(`
          INSERT OR IGNORE INTO dolphin_jobs (
            id, type, prompt, language, status, attempts, max_attempts,
            steps_json, result, sources_json, verified, error, locked_by,
            locked_at, created_at, updated_at, finished_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        `);
        for (const job of legacyJobs) {
          insertStmt.run(
            job.id, job.type, job.prompt, job.language, job.status,
            job.attempts, job.maxAttempts, JSON.stringify(job.steps),
            job.result, JSON.stringify(job.sources), job.verified ? 1 : 0, job.error,
            job.lockedBy, job.lockedAt, job.createdAt, job.updatedAt, job.finishedAt
          );
        }
        return await this.recoverInterruptedJobs();
      }
    } catch (err: any) {
      console.warn("node:sqlite unavailable, falling back to JSON store:", err?.message || err);
    }

    // 3. Fallback: atomic local JSON (honestly marked ephemeral)
    this.backend = "json_ephemeral";
    this.initialized = true;
    for (const job of legacyJobs) {
      this.memoryFallback.set(job.id, job);
    }
    return await this.recoverInterruptedJobs();
  }

  private async recoverInterruptedJobs(): Promise<string[]> {
    const now = new Date().toISOString();
    const staleCutoff = new Date(Date.now() - STALE_LOCK_MS).toISOString();
    const resumableIds: string[] = [];

    if (this.backend === "postgresql" && this.pgPool) {
      // Reset stale running jobs that exceeded lock lease or were abandoned by a prior process
      const resetRes = await this.pgPool.query(
        `UPDATE dolphin_jobs
         SET status = CASE WHEN attempts < max_attempts THEN 'queued' ELSE 'failed' END,
             error = CASE WHEN attempts < max_attempts THEN error ELSE 'Interrupted by server restart after max attempts.' END,
             locked_by = '',
             locked_at = NULL,
             updated_at = $1,
             finished_at = CASE WHEN attempts < max_attempts THEN NULL ELSE $1 END
         WHERE status = 'running' AND (locked_by <> $2 OR locked_at IS NULL OR locked_at < $3)
         RETURNING id, status`,
        [now, WORKER_ID, staleCutoff]
      );
      for (const r of resetRes.rows || []) {
        if (r.status === "queued") resumableIds.push(String(r.id));
      }
      const queuedRes = await this.pgPool.query(
        `SELECT id FROM dolphin_jobs WHERE status = 'queued' ORDER BY created_at ASC LIMIT 25`
      );
      for (const r of queuedRes.rows || []) {
        const id = String(r.id);
        if (!resumableIds.includes(id)) resumableIds.push(id);
      }
      return resumableIds;
    }

    if (this.backend === "sqlite_local" && this.sqliteDb) {
      const runningRows = this.sqliteDb
        .prepare(`SELECT * FROM dolphin_jobs WHERE status = 'running'`)
        .all() as Array<Record<string, any>>;
      const updateStmt = this.sqliteDb.prepare(`
        UPDATE dolphin_jobs
        SET status = ?, error = ?, locked_by = '', locked_at = NULL, updated_at = ?, finished_at = ?, steps_json = ?
        WHERE id = ?
      `);
      for (const row of runningRows) {
        const job = rowToJob(row);
        if (job.lockedBy === WORKER_ID && job.lockedAt && job.lockedAt >= staleCutoff) continue;
        if (job.attempts < job.maxAttempts) {
          job.steps.push("Recovered after server restart; re-queued safely");
          updateStmt.run("queued", job.error, now, null, JSON.stringify(job.steps), job.id);
          resumableIds.push(job.id);
        } else {
          job.steps.push("Failed: interrupted after max attempts");
          updateStmt.run(
            "failed",
            "Interrupted by server restart after max attempts.",
            now,
            now,
            JSON.stringify(job.steps),
            job.id
          );
        }
      }
      const queuedRows = this.sqliteDb
        .prepare(`SELECT id FROM dolphin_jobs WHERE status = 'queued' ORDER BY created_at ASC LIMIT 25`)
        .all() as Array<{ id: string }>;
      for (const r of queuedRows) {
        if (!resumableIds.includes(r.id)) resumableIds.push(r.id);
      }
      return resumableIds;
    }

    for (const job of this.memoryFallback.values()) {
      if (job.status === "running") {
        if (job.attempts < job.maxAttempts) {
          job.status = "queued";
          job.lockedBy = "";
          job.lockedAt = null;
          job.updatedAt = now;
          job.steps.push("Recovered after server restart; re-queued safely");
          resumableIds.push(job.id);
        } else {
          job.status = "failed";
          job.error = "Interrupted by server restart after max attempts.";
          job.finishedAt = now;
          job.updatedAt = now;
        }
      } else if (job.status === "queued") {
        resumableIds.push(job.id);
      }
    }
    await this.flush();
    return resumableIds;
  }

  async createJob(params: {
    type: ServerJobType;
    prompt: string;
    language: string;
    maxAttempts?: number;
  }): Promise<ServerJobRecord> {
    const now = new Date().toISOString();
    const id = `job_${crypto.randomBytes(6).toString("hex")}`;
    const job: ServerJobRecord = {
      id,
      type: params.type,
      prompt: params.prompt,
      language: params.language,
      status: "queued",
      attempts: 0,
      maxAttempts: Math.max(1, params.maxAttempts ?? 2),
      steps: [`Queued on ${this.backend}`],
      result: "",
      sources: [],
      verified: false,
      error: "",
      lockedBy: "",
      lockedAt: null,
      createdAt: now,
      updatedAt: now,
      finishedAt: null,
    };

    if (this.backend === "postgresql" && this.pgPool) {
      await this.pgPool.query(
        `INSERT INTO dolphin_jobs (
          id, type, prompt, language, status, attempts, max_attempts,
          steps_json, result, sources_json, verified, error, locked_by,
          locked_at, created_at, updated_at, finished_at
        ) VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17)`,
        [
          job.id, job.type, job.prompt, job.language, job.status,
          job.attempts, job.maxAttempts, JSON.stringify(job.steps),
          job.result, JSON.stringify(job.sources), job.verified, job.error,
          job.lockedBy, job.lockedAt, job.createdAt, job.updatedAt, job.finishedAt,
        ]
      );
      return job;
    }

    if (this.backend === "sqlite_local" && this.sqliteDb) {
      this.sqliteDb
        .prepare(`
          INSERT INTO dolphin_jobs (
            id, type, prompt, language, status, attempts, max_attempts,
            steps_json, result, sources_json, verified, error, locked_by,
            locked_at, created_at, updated_at, finished_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        `)
        .run(
          job.id, job.type, job.prompt, job.language, job.status,
          job.attempts, job.maxAttempts, JSON.stringify(job.steps),
          job.result, JSON.stringify(job.sources), job.verified ? 1 : 0, job.error,
          job.lockedBy, job.lockedAt, job.createdAt, job.updatedAt, job.finishedAt
        );
      return job;
    }

    this.memoryFallback.set(job.id, job);
    while (this.memoryFallback.size > MAX_RETAINED_JOBS) {
      const oldest = this.memoryFallback.keys().next().value;
      if (!oldest) break;
      this.memoryFallback.delete(oldest);
    }
    await this.flush();
    return job;
  }

  /**
   * Atomically claims a queued job so two concurrent triggers/restarts never duplicate execution.
   */
  async tryClaimJob(jobId: string): Promise<ServerJobRecord | null> {
    const now = new Date().toISOString();

    if (this.backend === "postgresql" && this.pgPool) {
      const res = await this.pgPool.query(
        `UPDATE dolphin_jobs
         SET status = 'running',
             attempts = attempts + 1,
             locked_by = $2,
             locked_at = $3,
             updated_at = $3
         WHERE id = $1 AND status = 'queued' AND attempts < max_attempts
         RETURNING *`,
        [jobId, WORKER_ID, now]
      );
      if (!res.rows || res.rows.length === 0) return null;
      return rowToJob(res.rows[0]);
    }

    if (this.backend === "sqlite_local" && this.sqliteDb) {
      const info = this.sqliteDb
        .prepare(`
          UPDATE dolphin_jobs
          SET status = 'running',
              attempts = attempts + 1,
              locked_by = ?,
              locked_at = ?,
              updated_at = ?
          WHERE id = ? AND status = 'queued' AND attempts < max_attempts
        `)
        .run(WORKER_ID, now, now, jobId);
      if (!info || Number(info.changes) !== 1) return null;
      return this.getJob(jobId);
    }

    const job = this.memoryFallback.get(jobId);
    if (!job || job.status !== "queued" || job.attempts >= job.maxAttempts) return null;
    job.status = "running";
    job.attempts += 1;
    job.lockedBy = WORKER_ID;
    job.lockedAt = now;
    job.updatedAt = now;
    await this.flush();
    return { ...job, steps: [...job.steps], sources: [...job.sources] };
  }

  async saveJob(job: ServerJobRecord): Promise<void> {
    job.updatedAt = new Date().toISOString();

    if (this.backend === "postgresql" && this.pgPool) {
      await this.pgPool.query(
        `UPDATE dolphin_jobs
         SET status = $2, attempts = $3, max_attempts = $4, steps_json = $5,
             result = $6, sources_json = $7, verified = $8, error = $9,
             locked_by = $10, locked_at = $11, updated_at = $12, finished_at = $13
         WHERE id = $1`,
        [
          job.id, job.status, job.attempts, job.maxAttempts,
          JSON.stringify(job.steps), job.result, JSON.stringify(job.sources),
          job.verified, job.error, job.lockedBy, job.lockedAt,
          job.updatedAt, job.finishedAt,
        ]
      );
      return;
    }

    if (this.backend === "sqlite_local" && this.sqliteDb) {
      this.sqliteDb
        .prepare(`
          UPDATE dolphin_jobs
          SET status = ?, attempts = ?, max_attempts = ?, steps_json = ?,
              result = ?, sources_json = ?, verified = ?, error = ?,
              locked_by = ?, locked_at = ?, updated_at = ?, finished_at = ?
          WHERE id = ?
        `)
        .run(
          job.status, job.attempts, job.maxAttempts, JSON.stringify(job.steps),
          job.result, JSON.stringify(job.sources), job.verified ? 1 : 0, job.error,
          job.lockedBy, job.lockedAt, job.updatedAt, job.finishedAt, job.id
        );
      return;
    }

    this.memoryFallback.set(job.id, { ...job, steps: [...job.steps], sources: [...job.sources] });
    await this.flush();
  }

  async getJob(jobId: string): Promise<ServerJobRecord | null> {
    if (this.backend === "postgresql" && this.pgPool) {
      const res = await this.pgPool.query(`SELECT * FROM dolphin_jobs WHERE id = $1`, [jobId]);
      return res.rows?.[0] ? rowToJob(res.rows[0]) : null;
    }
    if (this.backend === "sqlite_local" && this.sqliteDb) {
      const row = this.sqliteDb.prepare(`SELECT * FROM dolphin_jobs WHERE id = ?`).get(jobId);
      return row ? rowToJob(row as Record<string, any>) : null;
    }
    const found = this.memoryFallback.get(jobId);
    return found ? { ...found, steps: [...found.steps], sources: [...found.sources] } : null;
  }

  async listJobs(limit = 25): Promise<ServerJobRecord[]> {
    const safeLimit = Math.max(1, Math.min(100, Math.floor(limit)));
    if (this.backend === "postgresql" && this.pgPool) {
      const res = await this.pgPool.query(
        `SELECT * FROM dolphin_jobs ORDER BY created_at DESC LIMIT $1`,
        [safeLimit]
      );
      return (res.rows || []).map(rowToJob);
    }
    if (this.backend === "sqlite_local" && this.sqliteDb) {
      const rows = this.sqliteDb
        .prepare(`SELECT * FROM dolphin_jobs ORDER BY created_at DESC LIMIT ?`)
        .all(safeLimit) as Array<Record<string, any>>;
      return rows.map(rowToJob);
    }
    return Array.from(this.memoryFallback.values()).reverse().slice(0, safeLimit);
  }

  async getDiagnostics(): Promise<JobStoreDiagnostics> {
    let totalJobs = 0;
    let queuedCount = 0;
    let runningCount = 0;
    let failedCount = 0;

    if (this.backend === "postgresql" && this.pgPool) {
      const res = await this.pgPool.query(
        `SELECT
           COUNT(*)::int AS total,
           SUM(CASE WHEN status = 'queued' THEN 1 ELSE 0 END)::int AS queued,
           SUM(CASE WHEN status = 'running' THEN 1 ELSE 0 END)::int AS running,
           SUM(CASE WHEN status = 'failed' THEN 1 ELSE 0 END)::int AS failed
         FROM dolphin_jobs`
      );
      const r = res.rows?.[0] || {};
      totalJobs = Number(r.total || 0);
      queuedCount = Number(r.queued || 0);
      runningCount = Number(r.running || 0);
      failedCount = Number(r.failed || 0);
    } else if (this.backend === "sqlite_local" && this.sqliteDb) {
      const r = this.sqliteDb
        .prepare(
          `SELECT
             COUNT(*) AS total,
             SUM(CASE WHEN status = 'queued' THEN 1 ELSE 0 END) AS queued,
             SUM(CASE WHEN status = 'running' THEN 1 ELSE 0 END) AS running,
             SUM(CASE WHEN status = 'failed' THEN 1 ELSE 0 END) AS failed
           FROM dolphin_jobs`
        )
        .get() as Record<string, any>;
      totalJobs = Number(r?.total || 0);
      queuedCount = Number(r?.queued || 0);
      runningCount = Number(r?.running || 0);
      failedCount = Number(r?.failed || 0);
    } else {
      const all = Array.from(this.memoryFallback.values());
      totalJobs = all.length;
      queuedCount = all.filter((j) => j.status === "queued").length;
      runningCount = all.filter((j) => j.status === "running").length;
      failedCount = all.filter((j) => j.status === "failed").length;
    }

    const permanentPersistence =
      this.backend === "postgresql" || this.persistentDiskMounted;

    const note =
      this.backend === "postgresql"
        ? "Permanent PostgreSQL storage via DATABASE_URL."
        : this.persistentDiskMounted
        ? `SQLite/disk backed (${this.backend}) with RENDER_PERSISTENT_DISK=true.`
        : `Local ${this.backend} storage: NOT permanent on Render Free plan without DATABASE_URL (PostgreSQL) or a mounted Render Persistent Disk.`;

    return {
      storageBackend: this.backend,
      permanentPersistence,
      note,
      totalJobs,
      queuedCount,
      runningCount,
      failedCount,
    };
  }

  async flush(): Promise<void> {
    if (this.backend !== "json_ephemeral") return;
    if (this.persistInFlight) {
      this.persistQueued = true;
      return;
    }
    this.persistInFlight = true;
    try {
      await fs.promises.mkdir(this.dataDir, { recursive: true });
      const tmp = `${this.legacyJsonFile}.tmp`;
      const list = Array.from(this.memoryFallback.values()).slice(-MAX_RETAINED_JOBS);
      await fs.promises.writeFile(tmp, JSON.stringify(list, null, 2), "utf8");
      await fs.promises.rename(tmp, this.legacyJsonFile);
    } catch (err) {
      console.warn("Could not flush fallback jobs JSON:", err);
    } finally {
      this.persistInFlight = false;
      if (this.persistQueued) {
        this.persistQueued = false;
        void this.flush();
      }
    }
  }

  async close(): Promise<void> {
    try {
      if (this.pgPool) await this.pgPool.end();
    } catch {
      // ignore close errors
    }
    try {
      if (this.sqliteDb && typeof this.sqliteDb.close === "function") this.sqliteDb.close();
    } catch {
      // ignore close errors
    }
    await this.flush();
  }
}
