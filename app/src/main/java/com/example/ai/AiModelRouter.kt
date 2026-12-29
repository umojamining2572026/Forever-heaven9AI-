package com.example.ai

import com.example.data.AgentModelOption
import java.util.Locale

enum class RoutingTier(val label: String) {
    FAST("Fast (Simple)"),
    BALANCED("Balanced (Standard)"),
    DEEP("Deep Reasoning (Complex)"),
}

data class ModelRoutingDecision(
    val selectedModel: AgentModelOption,
    val tier: RoutingTier,
    val reasoningMode: Boolean,
    val reason: String,
    val fallbackChain: List<AgentModelOption>,
)

/**
 * Intelligent model router selecting the fastest economical model for simple requests
 * and deeper reasoning models only for complex tasks, without touching provider credentials.
 */
object AiModelRouter {
    private val SIMPLE_GREETINGS = setOf(
        "hi", "hey", "hello", "mwaramutse", "mwiriwe", "amakuru", "bite",
        "bonjour", "salut", "habari", "jambo", "ok", "okay", "sawa", "yego", "oya",
        "thanks", "thank you", "murakoze", "merci", "asante", "bye",
        "hola", "gracias", "olá", "obrigado", "hallo", "danke", "ciao", "grazie",
        "مرحبا", "شكرا", "你好", "谢谢", "नमस्ते", "привет", "こんにちは", "안녕하세요",
    )

    private val DEEP_KEYWORDS = listOf(
        "analyze", "analyse", "architecture", "algorithm", "debug", "refactor",
        "compare", "strategy", "forecast", "plan", "business plan", "contract",
        "legal", "explain step by step", "step-by-step", "solve", "prove",
        "kotlin", "python", "javascript", "typescript", "sql", "code", "bug",
        "error", "exception", "crash", "document", "summarize", "report",
        "sobanura", "koresha", "gereranya", "raporo", "umugambi", "ubucuruzi",
        "ikosa", "kosora", "tegura", "incamake", "comparer", "analyser", "rapport",
        "chambua", "linganisha", "mpango", "eleza", "analizar", "comparar", "explicar",
        "analysieren", "vergleichen", "erklären", "تحليل", "مقارنة", "خطة", "分析", "比较", "计划",
    )

    private val MATH_ONLY_REGEX = Regex("^[\\d\\s+\\-*/().,=]+$")

    fun route(
        prompt: String,
        preferredModel: AgentModelOption,
        autoRoutingEnabled: Boolean,
        hasImage: Boolean = false,
        forceReasoning: Boolean = false,
    ): ModelRoutingDecision {
        val clean = prompt.trim()
        val low = clean.lowercase(Locale.ROOT)
        val wordCount = clean.split(Regex("\\s+")).count { it.isNotBlank() }

        if (!autoRoutingEnabled && !forceReasoning) {
            return ModelRoutingDecision(
                selectedModel = preferredModel,
                tier = when (preferredModel) {
                    AgentModelOption.FLASH_LITE -> RoutingTier.FAST
                    AgentModelOption.HYDROGEN -> RoutingTier.BALANCED
                    AgentModelOption.FLASH -> RoutingTier.DEEP
                },
                reasoningMode = preferredModel == AgentModelOption.FLASH,
                reason = "Manual selection (${preferredModel.label})",
                fallbackChain = buildFallbackChain(preferredModel),
            )
        }

        if (forceReasoning || hasImage) {
            val target = AgentModelOption.FLASH
            return ModelRoutingDecision(
                selectedModel = target,
                tier = RoutingTier.DEEP,
                reasoningMode = true,
                reason = if (hasImage) "Image/document analysis requires deeper vision reasoning"
                else "Deep reasoning explicitly requested",
                fallbackChain = buildFallbackChain(target),
            )
        }

        val isSimpleGreeting = low in SIMPLE_GREETINGS || (wordCount <= 3 && low.length <= 24)
        val isSimpleMath = MATH_ONLY_REGEX.matches(clean)
        if ((isSimpleGreeting || isSimpleMath) && DEEP_KEYWORDS.none { low.contains(it) }) {
            val target = AgentModelOption.FLASH_LITE
            return ModelRoutingDecision(
                selectedModel = target,
                tier = RoutingTier.FAST,
                reasoningMode = false,
                reason = if (isSimpleMath) "Simple arithmetic routed to fastest model"
                else "Short greeting/query routed to fastest economical model",
                fallbackChain = buildFallbackChain(target),
            )
        }

        val hasDeepKeyword = DEEP_KEYWORDS.any { low.contains(it) }
        val isComplex = hasDeepKeyword || clean.length >= 220 || wordCount >= 38 || clean.contains("```")
        if (isComplex) {
            val target = AgentModelOption.FLASH
            return ModelRoutingDecision(
                selectedModel = target,
                tier = RoutingTier.DEEP,
                reasoningMode = true,
                reason = "Complex reasoning, planning, or technical task",
                fallbackChain = buildFallbackChain(target),
            )
        }

        val target = AgentModelOption.HYDROGEN
        return ModelRoutingDecision(
            selectedModel = target,
            tier = RoutingTier.BALANCED,
            reasoningMode = false,
            reason = "Standard conversation & multilingual Q&A",
            fallbackChain = buildFallbackChain(target),
        )
    }

    fun isSensitivePrompt(prompt: String): Boolean =
        AgentTaskRunner.isSensitiveAction(prompt)

    private fun buildFallbackChain(primary: AgentModelOption): List<AgentModelOption> =
        listOf(primary, AgentModelOption.HYDROGEN, AgentModelOption.FLASH_LITE, AgentModelOption.FLASH)
            .distinct()
}
