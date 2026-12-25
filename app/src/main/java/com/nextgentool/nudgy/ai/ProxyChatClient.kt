package com.nextgentool.nudgy.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit

/**
 * Batch 3 PR-2 — app → chat-proxy client (spec
 * chat-batch3-app-router-spec.md §3, §8 PR-2). Screen-independent:
 * the router/state machine (PR-3) and Quick Add (Batch 4) both call
 * this; nothing here knows about Compose or the ViewModel.
 *
 * Contract is the deployed Worker's (proxy/src/model.js +
 * index.js): unknown request fields are a 400, body ≤16 KiB, cap is
 * server-side only. This client therefore trims context to the
 * contract limits BEFORE sending (a 400 must never burn a turn) and
 * validates the 200 response a second time (§3.3 — the proxy checked
 * it, the app does not blindly trust it).
 *
 * Retry policy (§3.2/§3.4), all with the SAME requestId so the proxy
 * can never cut cap twice for one turn:
 * - 401 → one force-refresh token retry (cap was not cut).
 * - Network error (no answer) → one retry; if the first attempt did
 *   land, the proxy answers 409 and that is reported honestly.
 * - 429 rate_limited → one delayed retry.
 * - 502/503 → no retry (the proxy already retried the model once;
 *   the turn was refunded / never cut).
 *
 * The bearer token is only ever placed in the Authorization header:
 * never logged, never stored.
 */

// ---- Request context (spec §3.1) ----

data class ProxyTaskContext(
    val id: String,
    val title: String,
    /** yyyy-MM-dd */
    val date: String,
    /** HH:MM, or null when the task has no set time. */
    val time: String? = null,
    /** "task" / "schedule", or null. */
    val kind: String? = null,
    /** Prompt-v3 recurrence vocabulary, or null (PR #261 condition). */
    val recurrenceRule: String? = null
)

data class ProxyGroupContext(val name: String, val role: String)

data class ProxyHistoryEntry(val role: String, val text: String)

data class ProxyChatRequest(
    val message: String,
    /** ISO instant with offset, device-local. */
    val now: String,
    val timezone: String,
    /** App UI language: "bn" / "en" (model mirrors the message). */
    val language: String,
    val todayTasks: List<ProxyTaskContext> = emptyList(),
    val tomorrowTasks: List<ProxyTaskContext> = emptyList(),
    val history: List<ProxyHistoryEntry> = emptyList(),
    val groups: List<ProxyGroupContext> = emptyList(),
    val templates: List<String> = emptyList(),
    val appVersion: String? = null,
    /** One UUID per turn; retries reuse it (§3.4). */
    val requestId: String
)

// ---- Response (spec §3.3, proxy model.js validateModelOutput) ----

data class ProxyCap(
    val used: Int,
    val freeLimit: Int,
    val rewardedGranted: Int,
    val remaining: Int,
    val rewardedAvailable: Boolean
)

data class ProxyAction(
    val type: String,
    val title: String,
    val date: String? = null,
    val time: String? = null,
    val durationMinutes: Int? = null,
    val priority: String? = null,
    val category: String? = null,
    val recurrence: String? = null,
    val reminderMinutesBefore: Int? = null,
    val targetTaskId: String? = null,
    val groupName: String? = null,
    val location: String? = null,
    val confidence: Double? = null
)

data class ProxyClarifyOption(val label: String, val value: String? = null)

data class ProxyClarify(
    val question: String,
    val options: List<ProxyClarifyOption>,
    val targetTaskId: String? = null
)

data class ProxySuggestion(val kind: String, val label: String)

data class ProxyChatResponse(
    val promptVersion: String,
    val language: String,
    val reply: String,
    val actions: List<ProxyAction>,
    val clarify: ProxyClarify?,
    val suggestions: List<ProxySuggestion>,
    val cap: ProxyCap
)

/** Every outcome the router must handle distinctly (spec §3.3 table). */
enum class ProxyErrorKind {
    /** No signed-in user — no call was made (guest, D2). */
    NO_TOKEN,
    /** 400 — schema rejected; an app bug, cap untouched. */
    INVALID_REQUEST,
    /** 401 even after one force-refresh — sign-in problem. */
    UNAUTHORIZED,
    /** 409 — same requestId already settled; the answer was lost. */
    DUPLICATE,
    /** 413 — body too large; an app bug, cap untouched. */
    PAYLOAD_TOO_LARGE,
    /** 429 cap_exceeded — today's turns are gone (cap attached). */
    CAP_EXCEEDED,
    /** 429 rate_limited after the one delayed retry. */
    RATE_LIMITED,
    /** 502 — model failed; the turn was refunded (cap attached). */
    MODEL_FAILED,
    /** 503 chat_unavailable — kill-switch; cap not cut. */
    CHAT_UNAVAILABLE,
    /** 503 budget_exhausted — daily neuron ceiling; cap not cut. */
    BUDGET_EXHAUSTED,
    /** No answer after the one same-requestId retry. */
    NETWORK,
    /** 200 (or unexpected status) that failed second-layer validation. */
    INVALID_RESPONSE,
    /** 429 rewarded_limit — today's rewarded grants are used up. */
    REWARDED_LIMIT,
    /** 429 rewarded_too_soon — inside the claim gap (60s). */
    REWARDED_TOO_SOON
}

sealed interface ProxyChatResult {
    data class Success(val response: ProxyChatResponse) : ProxyChatResult
    data class Failure(val kind: ProxyErrorKind, val cap: ProxyCap? = null) : ProxyChatResult
}

sealed interface ProxyCapResult {
    data class Success(val cap: ProxyCap) : ProxyCapResult
    data class Failure(val kind: ProxyErrorKind, val cap: ProxyCap? = null) : ProxyCapResult
}

// ---- Transport seam (fake HTTP in unit tests) ----

data class ProxyHttpResponse(val status: Int, val body: String)

/**
 * One HTTP round-trip. Implementations throw [IOException] when no
 * answer arrived (the retryable case) and return every HTTP status
 * as a value. [bearerToken] goes in the Authorization header only.
 */
interface ProxyTransport {
    suspend fun execute(
        method: String,
        url: String,
        bearerToken: String,
        jsonBody: String?
    ): ProxyHttpResponse
}

/** Production transport: OkHttp, 20s ceiling (spec §3.3 timeout). */
class OkHttpProxyTransport : ProxyTransport {
    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    override suspend fun execute(
        method: String,
        url: String,
        bearerToken: String,
        jsonBody: String?
    ): ProxyHttpResponse = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $bearerToken")
        if (method == "POST") {
            builder.post((jsonBody ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }
        client.newCall(builder.build()).execute().use { response ->
            ProxyHttpResponse(response.code, response.body?.string() ?: "")
        }
    }

    private companion object {
        // Proxy model timeout is 15s + one retry inside the Worker;
        // waiting past 20s on the app side is meaningless (§3.3).
        const val TIMEOUT_SECONDS = 20L
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

class ProxyChatClient(
    private val tokenProvider: IdTokenProvider,
    private val transport: ProxyTransport = OkHttpProxyTransport(),
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val rateLimitRetryDelayMs: Long = 1_500L,
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {

    /** POST /v1/chat — one turn, retries per §3.2/§3.4. */
    suspend fun chat(request: ProxyChatRequest): ProxyChatResult {
        if (request.message.isBlank() || request.message.length > MAX_MESSAGE_CHARS ||
            request.requestId.isBlank()
        ) {
            // The proxy would 400 this; never spend a call on it.
            return ProxyChatResult.Failure(ProxyErrorKind.INVALID_REQUEST)
        }
        val body = buildRequestBody(request)
        val knownTaskIds = (request.todayTasks + request.tomorrowTasks)
            .map { it.id }.toSet()
        return when (val outcome = executeWithRetries("POST", "$baseUrl/v1/chat", body)) {
            is CallOutcome.Answered -> mapChatResponse(outcome.response, knownTaskIds)
            is CallOutcome.Failed -> ProxyChatResult.Failure(outcome.kind)
        }
    }

    /** GET /v1/cap — fresh server cap snapshot (§4.1). Read-only. */
    suspend fun fetchCap(): ProxyCapResult {
        return when (val outcome = executeWithRetries("GET", "$baseUrl/v1/cap", null)) {
            is CallOutcome.Answered -> {
                val response = outcome.response
                val cap = if (response.status == 200) parseCap(response.body) else null
                if (cap != null) {
                    ProxyCapResult.Success(cap)
                } else {
                    ProxyCapResult.Failure(mapErrorKind(response))
                }
            }
            is CallOutcome.Failed -> ProxyCapResult.Failure(outcome.kind)
        }
    }

    /**
     * POST /v1/rewarded/claim — one rewarded grant after a completed
     * ad (spec §4.3). Empty body, token only. NO network/rate-limit
     * retry: a second claim could grant a second turn, and a lost
     * answer is reconciled through [fetchCap] instead. The 401
     * force-refresh still applies — that request never reached the
     * claim logic. 429 maps to its own kinds ([ProxyErrorKind
     * .REWARDED_LIMIT] / [ProxyErrorKind.REWARDED_TOO_SOON]) with the
     * cap snapshot attached.
     */
    suspend fun claimRewarded(): ProxyCapResult {
        return when (
            val outcome = executeWithRetries(
                "POST", "$baseUrl/v1/rewarded/claim", "{}",
                retryNetwork = false, retryRateLimit = false
            )
        ) {
            is CallOutcome.Answered -> {
                val response = outcome.response
                val cap = parseCap(response.body)
                when {
                    response.status == 200 && cap != null ->
                        ProxyCapResult.Success(cap)
                    response.status == 429 -> ProxyCapResult.Failure(
                        when (errorCode(response.body)) {
                            "rewarded_limit" -> ProxyErrorKind.REWARDED_LIMIT
                            "rewarded_too_soon" -> ProxyErrorKind.REWARDED_TOO_SOON
                            else -> ProxyErrorKind.RATE_LIMITED
                        },
                        cap = cap
                    )
                    else -> ProxyCapResult.Failure(mapErrorKind(response), cap = cap)
                }
            }
            is CallOutcome.Failed -> ProxyCapResult.Failure(outcome.kind)
        }
    }

    // ---- retry engine ----

    private sealed interface CallOutcome {
        data class Answered(val response: ProxyHttpResponse) : CallOutcome
        data class Failed(val kind: ProxyErrorKind) : CallOutcome
    }

    /**
     * Shared 401-refresh / network / rate-limit retry policy. Every
     * retry resends the identical body (same requestId), so the
     * proxy's idempotency record — not luck — prevents a double cap
     * cut. Bounded: at most one retry of each kind.
     */
    private suspend fun executeWithRetries(
        method: String,
        url: String,
        jsonBody: String?,
        retryNetwork: Boolean = true,
        retryRateLimit: Boolean = true
    ): CallOutcome {
        var token = tokenProvider.idToken(forceRefresh = false)
            ?: return CallOutcome.Failed(ProxyErrorKind.NO_TOKEN)
        var refreshed = false
        var networkRetried = false
        var rateLimitRetried = false
        while (true) {
            val response = try {
                transport.execute(method, url, token, jsonBody)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (!retryNetwork || networkRetried) {
                    return CallOutcome.Failed(ProxyErrorKind.NETWORK)
                }
                networkRetried = true
                continue
            }
            when {
                response.status == 401 && !refreshed -> {
                    refreshed = true
                    token = tokenProvider.idToken(forceRefresh = true)
                        ?: return CallOutcome.Failed(ProxyErrorKind.UNAUTHORIZED)
                }
                response.status == 429 && retryRateLimit &&
                    errorCode(response.body) != "cap_exceeded" &&
                    !rateLimitRetried -> {
                    rateLimitRetried = true
                    sleeper(rateLimitRetryDelayMs)
                }
                else -> return CallOutcome.Answered(response)
            }
        }
    }

    // ---- response mapping + second-layer validation (§3.3) ----

    private fun mapChatResponse(
        response: ProxyHttpResponse,
        knownTaskIds: Set<String>
    ): ProxyChatResult {
        if (response.status != 200) {
            return ProxyChatResult.Failure(
                mapErrorKind(response),
                cap = parseCap(response.body)
            )
        }
        val parsed = parseChatResponse(response.body, knownTaskIds)
            ?: return ProxyChatResult.Failure(
                ProxyErrorKind.INVALID_RESPONSE,
                cap = parseCap(response.body)
            )
        return ProxyChatResult.Success(parsed)
    }

    private fun mapErrorKind(response: ProxyHttpResponse): ProxyErrorKind =
        when (response.status) {
            400 -> ProxyErrorKind.INVALID_REQUEST
            401 -> ProxyErrorKind.UNAUTHORIZED
            409 -> ProxyErrorKind.DUPLICATE
            413 -> ProxyErrorKind.PAYLOAD_TOO_LARGE
            429 -> if (errorCode(response.body) == "cap_exceeded") {
                ProxyErrorKind.CAP_EXCEEDED
            } else {
                ProxyErrorKind.RATE_LIMITED
            }
            502 -> ProxyErrorKind.MODEL_FAILED
            503 -> if (errorCode(response.body) == "budget_exhausted") {
                ProxyErrorKind.BUDGET_EXHAUSTED
            } else {
                ProxyErrorKind.CHAT_UNAVAILABLE
            }
            else -> ProxyErrorKind.INVALID_RESPONSE
        }

    private fun errorCode(body: String): String? = try {
        JSONObject(body).optString("error").ifEmpty { null }
    } catch (e: Exception) {
        null
    }

    /** Cap object from any response body that carries one; null if absent/bad. */
    private fun parseCap(body: String): ProxyCap? = try {
        val cap = JSONObject(body).optJSONObject("cap") ?: return null
        parseCapObject(cap)
    } catch (e: Exception) {
        null
    }

    private fun parseCapObject(cap: JSONObject): ProxyCap? {
        val used = cap.optInt("used", -1)
        val freeLimit = cap.optInt("freeLimit", -1)
        val rewardedGranted = cap.optInt("rewardedGranted", -1)
        val remaining = cap.optInt("remaining", -1)
        if (used < 0 || freeLimit < 0 || rewardedGranted < 0 || remaining < 0 ||
            !cap.has("rewardedAvailable")
        ) {
            return null
        }
        return ProxyCap(
            used = used,
            freeLimit = freeLimit,
            rewardedGranted = rewardedGranted,
            remaining = remaining,
            rewardedAvailable = cap.optBoolean("rewardedAvailable", false)
        )
    }

    /**
     * Second-layer validation mirroring proxy model.js
     * validateModelOutput: action types from the closed list, title
     * mandatory, date/time shapes real, targetTaskId inside the
     * context we sent. Any violation → null (execute nothing).
     */
    private fun parseChatResponse(
        body: String,
        knownTaskIds: Set<String>
    ): ProxyChatResponse? {
        val root = try {
            JSONObject(body)
        } catch (e: Exception) {
            return null
        }
        val language = root.optString("language")
        if (language !in LANGUAGES) return null
        val reply = root.optString("reply")
        if (reply.isBlank() || reply.length > 200) return null
        val capJson = root.optJSONObject("cap") ?: return null
        val cap = parseCapObject(capJson) ?: return null

        val actionsJson = root.optJSONArray("actions") ?: return null
        if (actionsJson.length() == 0 || actionsJson.length() > 10) return null
        val actions = ArrayList<ProxyAction>(actionsJson.length())
        for (i in 0 until actionsJson.length()) {
            val action = parseAction(actionsJson.optJSONObject(i), knownTaskIds)
                ?: return null
            actions.add(action)
        }

        val clarify = if (root.isNull("clarify")) {
            null
        } else {
            parseClarify(root.optJSONObject("clarify"), knownTaskIds) ?: return null
        }

        val suggestionsJson = root.optJSONArray("suggestions") ?: JSONArray()
        if (suggestionsJson.length() > 3) return null
        val suggestions = ArrayList<ProxySuggestion>(suggestionsJson.length())
        for (i in 0 until suggestionsJson.length()) {
            val s = suggestionsJson.optJSONObject(i) ?: return null
            val kind = s.optString("kind")
            val label = s.optString("label")
            if (kind !in SUGGESTION_KINDS || label.isEmpty() || label.length > 80) {
                return null
            }
            suggestions.add(ProxySuggestion(kind, label))
        }

        return ProxyChatResponse(
            promptVersion = root.optString("promptVersion"),
            language = language,
            reply = reply,
            actions = actions,
            clarify = clarify,
            suggestions = suggestions,
            cap = cap
        )
    }

    private fun parseAction(
        json: JSONObject?,
        knownTaskIds: Set<String>
    ): ProxyAction? {
        if (json == null) return null
        val type = json.optString("type")
        if (type !in ACTION_TYPES) return null
        val title = json.optString("title")
        if (title.isBlank() || title.length > 200) return null
        val date = json.optStringOrNull("date")
        if (date != null && !isRealDate(date)) return null
        val time = json.optStringOrNull("time")
        if (time != null && !TIME_REGEX.matches(time)) return null
        val targetTaskId = json.optStringOrNull("targetTaskId")
        if (targetTaskId != null && targetTaskId !in knownTaskIds) return null
        val confidence = if (json.isNull("confidence")) {
            null
        } else {
            json.optDouble("confidence", Double.NaN)
                .takeIf { !it.isNaN() && it in 0.0..1.0 } ?: return null
        }
        val duration = json.optIntOrNull("durationMinutes") ?: run {
            if (!json.isNull("durationMinutes")) return null else null
        }
        val reminder = json.optIntOrNull("reminderMinutesBefore") ?: run {
            if (!json.isNull("reminderMinutesBefore")) return null else null
        }
        if (duration != null && duration !in 0..10080) return null
        if (reminder != null && reminder !in 0..10080) return null
        return ProxyAction(
            type = type,
            title = title,
            date = date,
            time = time,
            durationMinutes = duration,
            priority = json.optStringOrNull("priority"),
            category = json.optStringOrNull("category"),
            recurrence = json.optStringOrNull("recurrence"),
            reminderMinutesBefore = reminder,
            targetTaskId = targetTaskId,
            groupName = json.optStringOrNull("groupName"),
            location = json.optStringOrNull("location"),
            confidence = confidence
        )
    }

    private fun parseClarify(
        json: JSONObject?,
        knownTaskIds: Set<String>
    ): ProxyClarify? {
        if (json == null) return null
        val question = json.optString("question")
        if (question.isBlank() || question.length > 200) return null
        val optionsJson = json.optJSONArray("options") ?: return null
        if (optionsJson.length() == 0 || optionsJson.length() > 4) return null
        val options = ArrayList<ProxyClarifyOption>(optionsJson.length())
        for (i in 0 until optionsJson.length()) {
            val option = optionsJson.optJSONObject(i) ?: return null
            val label = option.optString("label")
            if (label.isEmpty() || label.length > 80) return null
            val value = option.optStringOrNull("value")
            // 64 to match the proxy: values carry task ids, and real
            // task ids are 36-char UUIDs (32 rejected every one).
            if (value != null && value.length > 64) return null
            options.add(ProxyClarifyOption(label, value))
        }
        val targetTaskId = json.optStringOrNull("targetTaskId")
        if (targetTaskId != null && targetTaskId !in knownTaskIds) return null
        return ProxyClarify(question, options, targetTaskId)
    }

    // ---- request building: trim to contract, then fit 16 KiB ----

    /**
     * Build the exact contract body (spec §3.1): context trimmed to
     * the proxy's limits, invalid optional fields dropped to null
     * rather than 400-ing the whole turn, and the serialized body
     * shrunk under 16 KiB by dropping context from the tail
     * (tomorrow tasks → today tasks → history → templates → groups).
     * The message itself is never truncated.
     */
    internal fun buildRequestBody(request: ProxyChatRequest): String {
        var today = request.todayTasks.mapNotNull(::sanitizeTask)
        var tomorrow = request.tomorrowTasks.mapNotNull(::sanitizeTask)
        // Combined cap 40, today first (§3.1).
        today = today.take(MAX_CONTEXT_TASKS)
        tomorrow = tomorrow.take(MAX_CONTEXT_TASKS - today.size)
        var history = request.history
            .filter { it.role == "user" || it.role == "assistant" }
            .takeLast(MAX_HISTORY)
            .map { it.copy(text = it.text.take(MAX_HISTORY_CHARS)) }
        var groups = request.groups
            .filter { it.name.isNotBlank() && (it.role == "admin" || it.role == "member") }
            .take(MAX_GROUPS)
            .map { it.copy(name = it.name.take(MAX_NAME_CHARS)) }
        var templates = request.templates
            .filter { it.isNotBlank() }
            .take(MAX_TEMPLATES)
            .map { it.take(MAX_NAME_CHARS) }

        fun serialize(): String {
            val root = JSONObject()
            root.put("message", request.message)
            root.put("now", request.now)
            root.put("timezone", request.timezone)
            root.put("language", request.language)
            root.put("todayTasks", JSONArray(today.map(::taskJson)))
            root.put("tomorrowTasks", JSONArray(tomorrow.map(::taskJson)))
            root.put(
                "history",
                JSONArray(history.map {
                    JSONObject().put("role", it.role).put("text", it.text)
                })
            )
            // Optional fields only when present — absent keeps the
            // pre-PR-1 context shape (Batch 3 PR-1).
            if (groups.isNotEmpty()) {
                root.put(
                    "groups",
                    JSONArray(groups.map {
                        JSONObject().put("name", it.name).put("role", it.role)
                    })
                )
            }
            if (templates.isNotEmpty()) {
                root.put("templates", JSONArray(templates))
            }
            request.appVersion?.let { root.put("appVersion", it.take(32)) }
            root.put("requestId", request.requestId)
            return root.toString()
        }

        var body = serialize()
        while (body.toByteArray(Charsets.UTF_8).size > MAX_BODY_BYTES) {
            when {
                tomorrow.isNotEmpty() -> tomorrow = tomorrow.dropLast(1)
                today.isNotEmpty() -> today = today.dropLast(1)
                history.isNotEmpty() -> history = history.drop(1)
                templates.isNotEmpty() -> templates = templates.dropLast(1)
                groups.isNotEmpty() -> groups = groups.dropLast(1)
                else -> break // message alone over the limit: proxy 413s, honest
            }
            body = serialize()
        }
        return body
    }

    private fun sanitizeTask(task: ProxyTaskContext): ProxyTaskContext? {
        if (task.id.isBlank() || task.id.length > 64) return null
        if (task.title.isBlank()) return null
        if (!isRealDate(task.date)) return null
        return task.copy(
            title = task.title.take(MAX_TITLE_CHARS),
            time = task.time?.takeIf { TIME_REGEX.matches(it) },
            kind = task.kind?.takeIf { it == "task" || it == "schedule" },
            recurrenceRule = task.recurrenceRule?.takeIf { RECURRENCE_REGEX.matches(it) }
        )
    }

    private fun taskJson(task: ProxyTaskContext): JSONObject {
        val json = JSONObject()
        json.put("id", task.id)
        json.put("title", task.title)
        json.put("date", task.date)
        json.put("time", task.time ?: JSONObject.NULL)
        task.kind?.let { json.put("kind", it) }
        task.recurrenceRule?.let { json.put("recurrenceRule", it) }
        return json
    }

    private fun isRealDate(value: String): Boolean {
        if (!DATE_REGEX.matches(value)) return false
        return try {
            LocalDate.parse(value)
            true
        } catch (e: DateTimeParseException) {
            false
        }
    }

    companion object {
        // Not a secret — the bearer token is the security (spec §3.5).
        const val DEFAULT_BASE_URL =
            "https://nudgy-chat-proxy.nextgentoolbd.workers.dev"

        private const val MAX_BODY_BYTES = 16 * 1024
        private const val MAX_MESSAGE_CHARS = 2000
        private const val MAX_CONTEXT_TASKS = 40
        private const val MAX_TITLE_CHARS = 120
        private const val MAX_HISTORY = 4
        private const val MAX_HISTORY_CHARS = 500
        private const val MAX_GROUPS = 10
        private const val MAX_TEMPLATES = 20
        private const val MAX_NAME_CHARS = 80

        private val LANGUAGES = setOf("bn", "banglish", "en")
        private val ACTION_TYPES = setOf(
            "CREATE_TASK", "CREATE_SCHEDULE", "CREATE_SUBTASK", "FOCUS",
            "EDIT_TASK", "CANCEL_TASK", "COMPLETE_TASK", "SET_PRIORITY",
            "QUERY", "PLAN_DAY", "APPLY_TEMPLATE", "GROUP_ASSIGN",
            "CLARIFY", "NONE"
        )
        private val SUGGESTION_KINDS =
            setOf("TIME", "DUPLICATE", "CONFLICT", "RESCHEDULE")
        private val DATE_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")
        private val TIME_REGEX = Regex("""([01]\d|2[0-3]):[0-5]\d""")
        // Prompt-v3 recurrence vocabulary, mirroring proxy model.js.
        private val RECURRENCE_REGEX = Regex(
            """^(DAILY|WEEKLY:(MON|TUE|WED|THU|FRI|SAT|SUN)(,(MON|TUE|WED|THU|FRI|SAT|SUN))*|MONTHLY:([1-9]|[12]\d|3[01])|EVERY_N_DAYS:[1-9]\d*)$"""
        )
    }
}

private fun JSONObject.optStringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).ifEmpty { null }

private fun JSONObject.optIntOrNull(name: String): Int? {
    if (isNull(name)) return null
    val value = opt(name) as? Number ?: return null
    val asDouble = value.toDouble()
    return if (asDouble == asDouble.toInt().toDouble()) asDouble.toInt() else null
}
