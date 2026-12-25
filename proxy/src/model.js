// Model call + output validation for the chat proxy (Batch 2 PR-3).
// Spec: chat-batch2-proxy-cap-spec.md §1.2-§1.6, §6. F1: no fallback
// model — one retry on the same model, then honest failure + refund
// (refund itself lives in cap.js / index.js).
//
// The context shape sent to the model replicates the eval runner
// (chat-eval/runner_cloudflare_v3.py context_text) exactly: same keys,
// same upcoming_days table (today + 7), same "Context:\n…\n\nUser
// message:\n…" framing. Eval scored 93.0% on that shape; changing it
// would silently invalidate the eval.

import { PROMPT_VERSION, SYSTEM_PROMPT } from "./prompt.js";

export { PROMPT_VERSION };

// Hardcoded whitelist (spec §1.3-7): no request path can change this.
export const MODEL = "@cf/google/gemma-4-26b-a4b-it";
export const MODEL_TIMEOUT_MS = 15_000; // spec §1.6
// Eval-measured average when the API reports no usage (spec §4).
// v4 prompt targeted run 2026-12-22: 1725.8 neurons / 49 calls.
export const ESTIMATED_NEURONS_PER_CALL = 35.2;

const LANGUAGES = new Set(["bn", "banglish", "en"]);
const ACTION_TYPES = new Set([
  "CREATE_TASK", "CREATE_SCHEDULE", "CREATE_SUBTASK", "FOCUS",
  "EDIT_TASK", "CANCEL_TASK", "COMPLETE_TASK", "SET_PRIORITY",
  "QUERY", "PLAN_DAY", "APPLY_TEMPLATE", "GROUP_ASSIGN", "CLARIFY",
  "NONE",
]);
const SUGGESTION_KINDS = new Set(["TIME", "DUPLICATE", "CONFLICT", "RESCHEDULE"]);
const ACTION_FIELDS = new Set([
  "type", "title", "date", "time", "durationMinutes", "priority",
  "category", "recurrence", "reminderMinutesBefore", "targetTaskId",
  "groupName", "location", "confidence",
]);
const REQUEST_FIELDS = new Set([
  "message", "now", "timezone", "language", "todayTasks",
  "tomorrowTasks", "history", "groups", "templates", "appVersion",
  "requestId",
]);
const GROUP_FIELDS = new Set(["name", "role"]);
const TASK_FIELDS = new Set(["id", "title", "date", "time", "kind", "recurrenceRule"]);
// Prompt v4 recurrence vocabulary (also the eval context shape: eval
// tasks carried kind + recurrenceRule, and the prompt's cancel rule
// keys on "context shows recurrence" — stripping them would silently
// bypass the scope clarification).
const RECURRENCE_RE =
  /^(DAILY|WEEKLY:(MON|TUE|WED|THU|FRI|SAT|SUN)(,(MON|TUE|WED|THU|FRI|SAT|SUN))*|MONTHLY:([1-9]|[12]\d|3[01])|EVERY_N_DAYS:[1-9]\d*)$/;

const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;
const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;

function isRealDate(s) {
  if (typeof s !== "string" || !DATE_RE.test(s)) return false;
  const d = new Date(`${s}T00:00:00Z`);
  return !Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === s;
}

function isPlainObject(v) {
  return typeof v === "object" && v !== null && !Array.isArray(v);
}

function validTimezone(tz) {
  if (typeof tz !== "string" || tz.length === 0 || tz.length > 64) return false;
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}

/**
 * Validate the app → proxy chat request (spec §1.2). Unknown fields are
 * rejected, not ignored. Returns { ok: true, value } with defaults
 * applied, or { ok: false } (caller answers 400, cap untouched).
 */
export function validateChatRequest(body) {
  if (!isPlainObject(body)) return { ok: false };
  for (const key of Object.keys(body)) {
    if (!REQUEST_FIELDS.has(key)) return { ok: false };
  }
  const {
    message, now, timezone, language = "bn",
    todayTasks = [], tomorrowTasks = [], history = [],
    groups = [], templates = [], appVersion = null, requestId,
  } = body;

  if (typeof message !== "string" || message.trim().length === 0 ||
      message.length > 2000) return { ok: false };
  if (typeof now !== "string" || Number.isNaN(Date.parse(now))) {
    return { ok: false };
  }
  if (!validTimezone(timezone)) return { ok: false };
  if (!LANGUAGES.has(language)) return { ok: false };
  if (typeof requestId !== "string" || requestId.length === 0 ||
      requestId.length > 128) return { ok: false };
  if (appVersion !== null &&
      (typeof appVersion !== "string" || appVersion.length > 32)) {
    return { ok: false };
  }
  if (!Array.isArray(todayTasks) || !Array.isArray(tomorrowTasks) ||
      todayTasks.length + tomorrowTasks.length > 40) return { ok: false };
  for (const task of [...todayTasks, ...tomorrowTasks]) {
    if (!isPlainObject(task)) return { ok: false };
    for (const key of Object.keys(task)) {
      if (!TASK_FIELDS.has(key)) return { ok: false };
    }
    if (typeof task.id !== "string" || task.id.length === 0 ||
        task.id.length > 64) return { ok: false };
    if (typeof task.title !== "string" || task.title.length === 0 ||
        task.title.length > 120) return { ok: false };
    if (!isRealDate(task.date)) return { ok: false };
    if (task.time !== null && task.time !== undefined &&
        (typeof task.time !== "string" || !TIME_RE.test(task.time))) {
      return { ok: false };
    }
    if (task.kind !== null && task.kind !== undefined &&
        task.kind !== "task" && task.kind !== "schedule") {
      return { ok: false };
    }
    if (task.recurrenceRule !== null && task.recurrenceRule !== undefined &&
        (typeof task.recurrenceRule !== "string" ||
         !RECURRENCE_RE.test(task.recurrenceRule))) {
      return { ok: false };
    }
  }
  // Optional groups/templates (Batch 3 PR-1, spec §6.2): the prompt
  // already expects them in context (eval UC-22/23 shape) — pass them
  // through validated, never let the model guess group/template names.
  if (!Array.isArray(groups) || groups.length > 10) return { ok: false };
  for (const group of groups) {
    if (!isPlainObject(group)) return { ok: false };
    for (const key of Object.keys(group)) {
      if (!GROUP_FIELDS.has(key)) return { ok: false };
    }
    if (typeof group.name !== "string" || group.name.trim().length === 0 ||
        group.name.length > 80) return { ok: false };
    if (group.role !== "admin" && group.role !== "member") {
      return { ok: false };
    }
  }
  if (!Array.isArray(templates) || templates.length > 20) {
    return { ok: false };
  }
  for (const name of templates) {
    if (typeof name !== "string" || name.trim().length === 0 ||
        name.length > 80) return { ok: false };
  }
  if (!Array.isArray(history) || history.length > 4) return { ok: false };
  for (const entry of history) {
    if (!isPlainObject(entry)) return { ok: false };
    if (entry.role !== "user" && entry.role !== "assistant") {
      return { ok: false };
    }
    if (typeof entry.text !== "string" || entry.text.length > 500) {
      return { ok: false };
    }
  }
  return {
    ok: true,
    value: {
      message, now, timezone, language, todayTasks, tomorrowTasks,
      history, groups, templates, appVersion, requestId,
    },
  };
}

const BN_WEEKDAYS = {
  Monday: "সোমবার", Tuesday: "মঙ্গলবার", Wednesday: "বুধবার",
  Thursday: "বৃহস্পতিবার", Friday: "শুক্রবার", Saturday: "শনিবার",
  Sunday: "রবিবার",
};

/** Local wall-clock parts of an instant in a timezone. */
function localParts(instantMs, timezone) {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", second: "2-digit",
    hourCycle: "h23", weekday: "long",
  }).formatToParts(new Date(instantMs));
  const get = (type) => parts.find((p) => p.type === type)?.value;
  return {
    date: `${get("year")}-${get("month")}-${get("day")}`,
    time: `${get("hour")}:${get("minute")}:${get("second")}`,
    weekday: get("weekday"),
  };
}

function addDays(dateStr, days) {
  const d = new Date(`${dateStr}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + days);
  return d.toISOString().slice(0, 10);
}

function weekdayOf(dateStr) {
  return new Intl.DateTimeFormat("en-US", {
    timeZone: "UTC", weekday: "long",
  }).format(new Date(`${dateStr}T00:00:00Z`));
}

/**
 * Build the model messages exactly as the eval runner did. The
 * date-table is computed by the proxy from now+timezone (spec §1.3-6);
 * the app's claimed dates are never trusted for it.
 */
export function buildMessages(req) {
  const local = localParts(Date.parse(req.now), req.timezone);
  const upcomingDays = Array.from({ length: 8 }, (_, i) => {
    const date = addDays(local.date, i);
    const weekday = weekdayOf(date);
    return {
      date, weekday, weekday_bn: BN_WEEKDAYS[weekday], day_offset: i,
    };
  });
  const context = {
    now: `${local.date}T${local.time}`,
    timezone: req.timezone,
    // kind/recurrenceRule pass through only when present, matching the
    // eval context shape (prompt unchanged; cancel-scope clarification
    // depends on the model seeing recurrence).
    tasks: [...req.todayTasks, ...req.tomorrowTasks].map((t) => ({
      id: t.id, title: t.title, date: t.date, time: t.time ?? null,
      ...(t.kind ? { kind: t.kind } : {}),
      ...(t.recurrenceRule ? { recurrenceRule: t.recurrenceRule } : {}),
    })),
    history: req.history,
    // groups/templates only when present, in the eval context position
    // (after history, before weekday) and shape — absent/empty keeps
    // the pre-PR-1 context byte-for-byte.
    ...(req.groups?.length
      ? { groups: req.groups.map((g) => ({ name: g.name, role: g.role })) }
      : {}),
    ...(req.templates?.length ? { templates: [...req.templates] } : {}),
    weekday: local.weekday,
    upcoming_days: upcomingDays,
  };
  return [
    { role: "system", content: SYSTEM_PROMPT },
    {
      role: "user",
      content:
        `Context:\n${JSON.stringify(context)}\n\nUser message:\n${req.message}`,
    },
  ];
}

const TEMPLATE_REPLIES = {
  bn: "ঠিক আছে, করে দিলাম।",
  banglish: "Thik ache, kore dilam.",
  en: "Done.",
};

function validAction(action, knownTaskIds) {
  if (!isPlainObject(action)) return false;
  for (const key of Object.keys(action)) {
    if (!ACTION_FIELDS.has(key)) return false;
  }
  if (!ACTION_TYPES.has(action.type)) return false;
  // Title mandatory on every action (prompt v4 rule, spec §1.5).
  if (typeof action.title !== "string" || action.title.trim().length === 0 ||
      action.title.length > 200) return false;
  if (action.date !== null && action.date !== undefined &&
      !isRealDate(action.date)) return false;
  if (action.time !== null && action.time !== undefined &&
      (typeof action.time !== "string" || !TIME_RE.test(action.time))) {
    return false;
  }
  if (action.targetTaskId !== null && action.targetTaskId !== undefined &&
      !knownTaskIds.has(action.targetTaskId)) return false;
  if (action.confidence !== null && action.confidence !== undefined &&
      (typeof action.confidence !== "number" ||
       action.confidence < 0 || action.confidence > 1)) return false;
  for (const field of ["durationMinutes", "reminderMinutesBefore"]) {
    const v = action[field];
    if (v !== null && v !== undefined &&
        (!Number.isInteger(v) || v < 0 || v > 10080)) return false;
  }
  for (const field of ["priority", "category", "recurrence", "groupName", "location"]) {
    const v = action[field];
    if (v !== null && v !== undefined &&
        (typeof v !== "string" || v.length > 120)) return false;
  }
  return true;
}

function validClarify(clarify, knownTaskIds) {
  if (clarify === null || clarify === undefined) return true;
  if (!isPlainObject(clarify)) return false;
  if (typeof clarify.question !== "string" ||
      clarify.question.trim().length === 0 ||
      clarify.question.length > 200) return false;
  if (!Array.isArray(clarify.options) || clarify.options.length === 0 ||
      clarify.options.length > 4) return false;
  for (const option of clarify.options) {
    if (!isPlainObject(option)) return false;
    if (typeof option.label !== "string" || option.label.length === 0 ||
        option.label.length > 80) return false;
    // 64, not 32: clarify values carry task ids, and real task ids are
    // 36-char UUIDs — a 32 cap rejected every UUID-valued option.
    if (option.value !== undefined &&
        (typeof option.value !== "string" || option.value.length > 64)) {
      return false;
    }
  }
  if (clarify.targetTaskId !== null && clarify.targetTaskId !== undefined &&
      !knownTaskIds.has(clarify.targetTaskId)) return false;
  return true;
}

/**
 * Unwrap the two shape slips the model makes in rich context
 * (device-proven 2026-12-24, ~30% of rich-context turns): an action
 * nested under its type name ({"CREATE_TASK": {...}} instead of
 * {"type": "CREATE_TASK", ...}) and a clarify object nested inside
 * an action instead of at the top level. Normalizing before
 * validation turns those turns into successes; the retry rarely
 * helps because the model repeats the same shape. Returns the
 * normalized output plus the slip categories seen (for category-only
 * logging — never message or title text). Anything still malformed
 * after unwrapping is rejected by validation as before.
 */
export function normalizeModelOutput(output) {
  const categories = new Set();
  if (!isPlainObject(output) || !Array.isArray(output.actions)) {
    return { output, categories };
  }
  let clarify = output.clarify ?? null;
  const actions = output.actions.map((raw) => {
    let action = raw;
    // Unwrap {"CREATE_TASK": {...}} (possibly twice-nested), keeping
    // any sibling fields the model put next to the wrapper. The type
    // is only stamped on after the loop, so a second wrapper is not
    // mistaken for a flat action; conflicting wrappers or sibling
    // fields that disagree with the inner action stay malformed and
    // validation rejects them (never silently pick one value).
    let wrapperType = null;
    for (let depth = 0; depth < 3 && isPlainObject(action); depth++) {
      const wrappers = Object.keys(action).filter(
        (k) => ACTION_TYPES.has(k) && isPlainObject(action[k]),
      );
      if (wrappers.length !== 1 || ACTION_TYPES.has(action.type)) break;
      const [type] = wrappers;
      if (wrapperType !== null && wrapperType !== type) break;
      const { [type]: inner, ...siblings } = action;
      const conflict = Object.keys(siblings).some(
        (k) => k !== "clarify" &&
          inner[k] !== undefined && inner[k] !== siblings[k],
      );
      if (conflict) break;
      wrapperType = type;
      action = { ...inner, ...siblings };
      categories.add("nested-action");
    }
    if (wrapperType !== null && isPlainObject(action) &&
        !Object.keys(action).some(
          (k) => ACTION_TYPES.has(k) && isPlainObject(action[k]),
        )) {
      action = { ...action, type: wrapperType };
    }
    // Lift a clarify nested inside the action to the top level. A
    // nested clarify that differs from an existing top-level one is
    // left in place, so validation rejects the turn instead of
    // silently discarding an unvalidated object.
    if (isPlainObject(action) && "clarify" in action) {
      const { clarify: nested, ...rest } = action;
      if (nested === null || nested === undefined) {
        action = rest;
        categories.add("nested-clarify");
      } else if (clarify === null) {
        clarify = nested;
        action = rest;
        categories.add("nested-clarify");
      } else if (JSON.stringify(nested) === JSON.stringify(clarify)) {
        action = rest;
        categories.add("nested-clarify");
      }
    }
    return action;
  });
  return { output: { ...output, actions, clarify }, categories };
}

/**
 * Validate model output (spec §1.5). Returns { ok: true, value } with
 * the normalized response body (minus cap), or { ok: false, category }
 * where category names the failure class for logging (no user text).
 * A bad reply alone does not invalidate good actions: the template
 * reply replaces it (D6, spec §1.6) and the turn still counts.
 */
export function validateModelOutput(output, knownTaskIds) {
  if (!isPlainObject(output)) return { ok: false, category: "parse" };
  const normalized = normalizeModelOutput(output);
  output = normalized.output;
  const fail = (category) => ({
    ok: false, category, normalized: [...normalized.categories],
  });
  if (!LANGUAGES.has(output.language)) return fail("invalid-language");
  if (!Array.isArray(output.actions) || output.actions.length === 0 ||
      output.actions.length > 10) return fail("invalid-actions");
  for (const action of output.actions) {
    if (!validAction(action, knownTaskIds)) {
      return fail("invalid-action-field");
    }
  }
  if (!validClarify(output.clarify, knownTaskIds)) {
    return fail("invalid-clarify");
  }
  // Prompt contract: clarify non-null ⇔ exactly one CLARIFY action.
  // Without this, a clarify lifted out of a CREATE_TASK would let the
  // client execute the task before the user answers the question.
  if (output.clarify !== null && output.clarify !== undefined &&
      (output.actions.length !== 1 ||
       output.actions[0].type !== "CLARIFY")) {
    return fail("invalid-clarify");
  }
  const suggestions = output.suggestions ?? [];
  if (!Array.isArray(suggestions) || suggestions.length > 3) {
    return fail("invalid-suggestions");
  }
  for (const s of suggestions) {
    if (!isPlainObject(s) || !SUGGESTION_KINDS.has(s.kind) ||
        typeof s.label !== "string" || s.label.length === 0 ||
        s.label.length > 80) return fail("invalid-suggestions");
  }
  const reply =
    typeof output.reply === "string" && output.reply.trim().length > 0 &&
    output.reply.length <= 200
      ? output.reply
      : TEMPLATE_REPLIES[output.language];
  return {
    ok: true,
    normalized: [...normalized.categories],
    value: {
      promptVersion: PROMPT_VERSION,
      language: output.language,
      reply,
      actions: output.actions,
      clarify: output.clarify ?? null,
      suggestions,
    },
  };
}

/** Extract the model's JSON object from a Workers AI result. */
export function parseModelResult(result) {
  let content = result?.response;
  if (content === undefined || content === null) {
    content = result?.choices?.[0]?.message?.content;
  }
  if (isPlainObject(content)) return content;
  if (typeof content !== "string") return null;
  let text = content.trim();
  if (text.startsWith("```")) {
    text = text.replace(/^```(?:json)?/i, "").replace(/```$/, "").trim();
  }
  const start = text.indexOf("{");
  const end = text.lastIndexOf("}");
  if (start < 0 || end < start) return null;
  try {
    return JSON.parse(text.slice(start, end + 1));
  } catch {
    return null;
  }
}

function isQuotaError(err) {
  const text = `${err?.code ?? ""} ${err?.status ?? ""} ${err?.message ?? err}`;
  return /\b429\b|4006|quota|rate.?limit/i.test(text);
}

/**
 * One model attempt. Returns { output, neurons } on a parseable answer,
 * or throws { quota: boolean } on failure. Neurons come from reported
 * usage when present, else the eval average (marked estimated by the
 * caller via the returned flag).
 */
async function attemptOnce(ai, messages, timeoutMs) {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(
      () => reject(Object.assign(
        new Error("model_timeout"), { quota: false, timeout: true },
      )),
      timeoutMs,
    );
  });
  let result;
  try {
    result = await Promise.race([
      ai.run(MODEL, {
        messages,
        temperature: 0.1, // eval setting
        max_tokens: 1024,
        // Mandatory: without it calls time out (eval-proven).
        chat_template_kwargs: { enable_thinking: false },
      }),
      timeout,
    ]);
  } catch (err) {
    throw { quota: isQuotaError(err), timeout: err?.timeout === true, cause: err };
  } finally {
    clearTimeout(timer);
  }
  const usage = result?.usage ?? {};
  const neurons =
    typeof usage.neurons === "number" ? usage.neurons : null;
  return { output: parseModelResult(result), neurons };
}

/**
 * Call the model with F1 policy: one retry on the same model for
 * error/timeout/invalid output; quota exhaustion is not retried
 * (kill-switch layer 3, spec §3.5).
 *
 * Returns one of:
 *  { ok: true, value, neurons, estimated }  validated response body
 *  { ok: false, error: "budget_exhausted", neurons, estimated }
 *  { ok: false, error: "model_failed", neurons, estimated }
 * neurons accumulate across attempts so the daily counter stays honest.
 */
export async function callModel(
  ai, req, { timeoutMs = MODEL_TIMEOUT_MS, beforeRetry = null } = {},
) {
  const messages = buildMessages(req);
  const knownTaskIds = new Set(
    [...req.todayTasks, ...req.tomorrowTasks].map((t) => t.id),
  );
  let neurons = 0;
  let estimated = false;
  const addNeurons = (n) => {
    if (n === null) {
      neurons += ESTIMATED_NEURONS_PER_CALL;
      estimated = true;
    } else {
      neurons += n;
    }
  };

  for (let attempt = 0; attempt < 2; attempt++) {
    if (attempt === 1 && beforeRetry && !(await beforeRetry())) {
      // Kill-switch tripped between attempts: no second spend.
      return { ok: false, error: "budget_exhausted", neurons, estimated };
    }
    let outcome;
    try {
      outcome = await attemptOnce(ai, messages, timeoutMs);
    } catch (err) {
      addNeurons(null);
      // Category only — never the user message or task titles.
      console.log(JSON.stringify({
        event: "model_attempt_failed",
        category: err.quota ? "quota" : err.timeout ? "timeout" : "model-error",
        attempt,
      }));
      if (err.quota) {
        return { ok: false, error: "budget_exhausted", neurons, estimated };
      }
      continue;
    }
    addNeurons(outcome.neurons);
    if (outcome.output === null) {
      console.log(JSON.stringify({
        event: "model_attempt_failed", category: "parse", attempt,
      }));
    } else {
      const validated = validateModelOutput(outcome.output, knownTaskIds);
      if (validated.normalized?.length) {
        console.log(JSON.stringify({
          event: "model_output_normalized",
          categories: validated.normalized,
          attempt,
          accepted: validated.ok,
        }));
      }
      if (validated.ok) {
        return { ok: true, value: validated.value, neurons, estimated };
      }
      console.log(JSON.stringify({
        event: "model_attempt_failed",
        category: validated.category ?? "invalid-output",
        attempt,
      }));
    }
    // Invalid output: fall through to the single retry (F1).
  }
  return { ok: false, error: "model_failed", neurons, estimated };
}
