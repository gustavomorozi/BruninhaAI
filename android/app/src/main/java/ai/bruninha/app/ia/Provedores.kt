package ai.bruninha.app.ia

data class Provedor(
    val id: String,
    val nome: String,
    val base: String,
    val modeloSugerido: String,
    val exigeChave: Boolean,
    val ajuda: String,
    val siteDaChave: String,
    /** Fala o formato próprio da Anthropic; os outros falam o da OpenAI. */
    val anthropic: Boolean = false,
) {
    /** [personalizado] só vale para quem não tem endereço fixo: a chave dos outros nunca vai para lá. */
    fun endereco(personalizado: String): String = base.ifEmpty { personalizado.trim().trimEnd('/') }
}

/** Modelos sugeridos conferidos em 2026-12-16; a pessoa escolhe outro na lista do provedor. */
object Provedores {
    val lista: List<Provedor> = listOf(
        Provedor(
            "openai", "OpenAI", "https://api.openai.com/v1", "gpt-6-luna", true,
            "Pago por uso; veja a política de dados antes de usar.",
            "https://platform.openai.com/api-keys",
        ),
        Provedor(
            "gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-3.5-flash-lite", true,
            "No plano grátis, o Google pode usar as conversas para melhorar os produtos dele.",
            "https://aistudio.google.com/apikey",
        ),
        Provedor(
            "claude", "Claude (Anthropic)", "https://api.anthropic.com/v1", "claude-haiku-5-5", true,
            "Pago por uso; veja a política de dados antes de usar.",
            "https://console.anthropic.com/settings/keys", anthropic = true,
        ),
        Provedor(
            "openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "nvidia/nemotron-3.5-lightning:free", true,
            "Reúne modelos de várias empresas, alguns grátis; veja a política de dados de cada um.",
            "https://openrouter.ai/keys",
        ),
        Provedor(
            "deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", true,
            "Pago por uso; veja a política de dados antes de usar.",
            "https://platform.deepseek.com/api_keys",
        ),
        Provedor(
            "glm", "GLM (Z.ai)", "https://api.z.ai/api/paas/v4", "glm-5.3-flash", true,
            "Modelos da Z.ai; veja a política de dados antes de usar.",
            "https://z.ai/manage-apikey/apikey-list",
        ),
        Provedor(
            "nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1", "nvidia/nemotron-3.5-lightning-30b-a3b", true,
            "Serviço de testes da NVIDIA; veja a política de dados antes de usar.",
            "https://build.nvidia.com/settings/api-keys",
        ),
        Provedor(
            "personalizado", "Personalizado", "", "", false,
            "Qualquer serviço compatível com a OpenAI, como o Ollama na sua rede; a chave é opcional.",
            "",
        ),
    )

    fun de(id: String): Provedor? = lista.firstOrNull { it.id == id }
}
