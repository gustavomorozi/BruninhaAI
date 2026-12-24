package ai.bruninha.app.dados

import ai.bruninha.app.base.Cofre
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Onde o texto já cifrado fica guardado. */
interface Armazem {
    fun ler(nome: String): String?
    /** @throws IOException se não chegou ao disco. */
    fun gravar(nome: String, valor: String)
    fun apagar(nome: String)
    fun limpar()
}

/**
 * AES-GCM com nome e destino como dado autenticado: trocar a entrada de lugar ou de destino
 * não decifra. Formato: versão|impressão do destino|iv|dados.
 */
class CofreCifrado(
    private val chave: () -> SecretKey,
    private val armazem: Armazem,
    private val aoPerderChave: () -> Unit,
) : Cofre {
    @Synchronized
    override fun guardar(nome: String, destino: String, valor: String) {
        val selado = try {
            try {
                selar(nome, destino, valor)
            } catch (_: Exception) {
                // O Keystore às vezes falha por um instante, e trocar a chave perderia as outras entradas.
                Thread.sleep(300)
                try {
                    selar(nome, destino, valor)
                } catch (_: Exception) {
                    aoPerderChave()
                    selar(nome, destino, valor)
                }
            }
        } catch (_: Exception) {
            throw IOException(NAO_SALVOU)
        }
        try {
            armazem.gravar(nome, selado)
        } catch (_: Exception) {
            throw IOException(NAO_SALVOU)
        }
    }

    @Synchronized
    override fun ler(nome: String, destino: String): String? = try {
        val partes = armazem.ler(nome)?.split('|')
        if (partes == null || partes.size != 4 || partes[0] != VERSAO || partes[1] != impressao(destino)) {
            null
        } else {
            val cifra = Cipher.getInstance(ALGORITMO)
            cifra.init(Cipher.DECRYPT_MODE, chave(), GCMParameterSpec(128, Base64.getDecoder().decode(partes[2])))
            cifra.updateAAD(rotulo(nome, destino))
            String(cifra.doFinal(Base64.getDecoder().decode(partes[3])), Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }

    @Synchronized
    override fun apagar(nome: String) = armazem.apagar(nome)

    @Synchronized
    override fun apagarTudo() = armazem.limpar()

    private fun selar(nome: String, destino: String, valor: String): String {
        val cifra = Cipher.getInstance(ALGORITMO)
        cifra.init(Cipher.ENCRYPT_MODE, chave()) // o IV é sorteado pelo provedor a cada vez
        cifra.updateAAD(rotulo(nome, destino))
        val dados = cifra.doFinal(valor.toByteArray(Charsets.UTF_8))
        val base64 = Base64.getEncoder()
        return listOf(VERSAO, impressao(destino), base64.encodeToString(cifra.iv), base64.encodeToString(dados))
            .joinToString("|")
    }

    private fun rotulo(nome: String, destino: String) = "$nome\n$destino".toByteArray(Charsets.UTF_8)

    private fun impressao(destino: String): String = Base64.getEncoder()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(destino.toByteArray(Charsets.UTF_8)))

    private companion object {
        const val VERSAO = "1"
        const val ALGORITMO = "AES/GCM/NoPadding"
        const val NAO_SALVOU = "Não consegui salvar a chave neste aparelho. Tente de novo."
    }
}

/** A chave mestra fica no Keystore do Android e não sai de lá. */
class CofreAndroid private constructor(cofre: CofreCifrado) : Cofre by cofre {
    constructor(contexto: Context) : this(
        CofreCifrado(::chaveDoAparelho, ArmazemPrefs(contexto.applicationContext), ::apagarChave),
    )
}

private class ArmazemPrefs(contexto: Context) : Armazem {
    private val prefs = contexto.getSharedPreferences("cofre", Context.MODE_PRIVATE)

    override fun ler(nome: String): String? = prefs.getString(nome, null)

    override fun gravar(nome: String, valor: String) {
        if (!prefs.edit().putString(nome, valor).commit()) throw IOException("não gravou")
    }

    override fun apagar(nome: String) {
        if (!prefs.edit().remove(nome).commit()) throw IOException("Não consegui apagar a chave. Tente de novo.")
    }

    override fun limpar() {
        if (!prefs.edit().clear().commit()) throw IOException("Não consegui apagar as chaves. Tente de novo.")
    }
}

private const val LOJA = "AndroidKeyStore"
private const val APELIDO = "bruninha.cofre.v1"

private fun loja(): KeyStore = KeyStore.getInstance(LOJA).apply { load(null) }

@Synchronized
private fun chaveDoAparelho(): SecretKey {
    (loja().getKey(APELIDO, null) as? SecretKey)?.let { return it }
    return gerar()
}

// Sem StrongBox de propósito: ele leva centenas de ms por leitura, e a chave já não sai do hardware seguro.
private fun gerar(): SecretKey {
    val regras = KeyGenParameterSpec.Builder(APELIDO, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, LOJA).run {
        init(regras.build())
        generateKey()
    }
}

@Synchronized
private fun apagarChave() {
    runCatching { loja().deleteEntry(APELIDO) }
}
