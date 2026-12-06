package ai.prompix.android.data

import java.util.Locale

// Public catalogue identifiers and their official brand spellings.
private val families = mapOf(
    "gpt-image" to "GPT Image",
    "nano-banana" to "Nano Banana",
    "grok-imagine" to "Grok Imagine",
    "midjourney" to "Midjourney",
    "flux" to "FLUX",
    "seedream" to "Seedream",
    "ideogram" to "Ideogram",
    "qwen-image" to "Qwen Image",
    "stable-diffusion" to "Stable Diffusion",
    "seedance" to "Seedance",
    "veo" to "Veo",
    "kling" to "Kling",
    "hailuo" to "Hailuo",
    "runway" to "Runway",
    "wan" to "Wan",
    "claude" to "Claude",
    "gpt" to "GPT",
    "gemini" to "Gemini",
    "grok" to "Grok",
    "kimi" to "Kimi",
    "deepseek" to "DeepSeek",
)
private val placeholders = setOf(
    "unspecified", "unknown", "other", "agent skills", "通用对话模型", "通用文本模型",
    "通用代码模型", "图像模型", "v0 / 网站生成工具", "image model", "language model", "text model", "code model",
)

internal fun modelFamilyLabel(id: String?): String? = families[id?.trim()?.lowercase(Locale.ROOT)]

internal fun modelLabel(rawName: String, familyId: String?): String? =
    rawName.trim().takeIf { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in placeholders } ?: modelFamilyLabel(familyId)
