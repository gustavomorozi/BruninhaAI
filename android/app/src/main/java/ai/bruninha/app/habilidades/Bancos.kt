package ai.bruninha.app.habilidades

/**
 * O que é dinheiro ou senha fica fora do alcance dela: não abre, não lista e não comenta. Na dúvida, recusa:
 * errar para este lado só custa a pessoa tocar no ícone.
 */
object Bancos {
    const val RECUSA = "Por segurança, não mexo em aplicativos de banco, pagamento ou senhas. Abra você pelo ícone."

    private val NOME = Regex(
        """\b(?:banco|bank|banking|nubank|itau|itaucard|iti|bradesco|santander|bb|caixa tem|caixa econ\w*|fgts|inter|c6|next|neon|""" +
            """safra|btg|pactual|xp|rico|clear|sicoob|sicredi|banrisul|banestes|original|digio|picpay|pagbank|""" +
            """pagseguro|mercado ?pago|recargapay|paypal|stone|infinitepay|ton|will|pan|bmg|agibank|daycoval|sofisa|""" +
            """credito|cartao|cartoes|credicard|porto bank|serasa|consorcio|pix|pay|wallet|carteira|invest\w*|""" +
            """corretora|toro|avenue|nomad|wise|remessa|binance|coinbase|bitcoin|cripto\w*|crypto\w*|metamask|blockchain|""" +
            """gov[ .]?br|receita federal|inss|irpf|e ?cac|autenticador|authenticator|authy|token|itoken|""" +
            """senhas?|password|passwords|bitwarden|1password|lastpass|dashlane|keepass\w*|cofre|pass)\b""",
    )

    // Pedaços do nome do pacote; "caixa" só aqui, porque na fala também é a caixa de som.
    private val PACOTE = Regex(
        """bank|banco|itau|bradesco|santander|nubank|picpay|pagseguro|mercadopago|sicoob|sicredi|banrisul|""" +
            """^br\.com\.(?:bb|gabba|intermedium|uol\.ps|original|safra|xp|rico|btg)|^br\.gov\.|^com\.nu\.|^com\.c6|""" +
            """gov\.caixa|caixa\.|paypal|wallet|walletnfcrel|spay|samsungpay|binance|coinbase|crypto|metamask|blockchain|""" +
            """authenticator|\bazure\.authenticator|authy|bitwarden|onepassword|lastpass|dashlane|keepass|serasa|invest""",
    )

    fun cita(texto: String) = NOME.containsMatchIn(normalizar(texto, ""))

    fun eh(nome: String, pacote: String) = cita(nome) || PACOTE.containsMatchIn(pacote.lowercase())
}
