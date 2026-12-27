package com.exemplo.editorvideo

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

data class Legenda(val inicioMs: Long, val fimMs: Long, val texto: String)

/** Legendas automáticas em português, processadas no próprio celular (Vosk). */
object Legendas {
    private const val NOME = "vosk-model-small-pt-0.3"
    private const val URL_MODELO = "https://alphacephei.com/vosk/models/$NOME.zip"

    /** Baixa o modelo de voz apenas na primeira vez. */
    private fun pastaModelo(ctx: Context, aviso: (String) -> Unit): File {
        val pasta = File(ctx.filesDir, NOME)
        if (pasta.exists()) return pasta
        aviso("Baixando o modelo de voz (só na primeira vez)...")
        val temp = File(ctx.filesDir, "temp_modelo")
        temp.deleteRecursively()
        temp.mkdirs()
        ZipInputStream(URL(URL_MODELO).openStream()).use { zip ->
            while (true) {
                val item = zip.nextEntry ?: break
                val destino = File(temp, item.name)
                require(destino.canonicalPath.startsWith(temp.canonicalPath + File.separator))
                if (item.isDirectory) destino.mkdirs()
                else {
                    destino.parentFile?.mkdirs()
                    destino.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        check(File(temp, NOME).renameTo(pasta)) { "Falha ao instalar o modelo de voz" }
        temp.deleteRecursively()
        return pasta
    }

    fun gerar(ctx: Context, clipes: List<Clipe>, aviso: (String) -> Unit): List<Legenda> {
        val resultado = mutableListOf<Legenda>()
        Model(pastaModelo(ctx, aviso).absolutePath).use { modelo ->
            var deslocamento = 0L
            clipes.forEachIndexed { i, clipe ->
                aviso("Ouvindo o clipe ${i + 1} de ${clipes.size}...")
                Recognizer(modelo, Audio.TAXA.toFloat()).use { rec ->
                    rec.setWords(true)
                    Audio.decodificar(ctx, clipe.uri, clipe.inicioMs, clipe.fimMs) { bloco ->
                        if (rec.acceptWaveForm(bloco, bloco.size)) ler(rec.result, deslocamento, resultado)
                    }
                    ler(rec.finalResult, deslocamento, resultado)
                }
                deslocamento += clipe.fimMs - clipe.inicioMs
            }
        }
        return resultado
    }

    private fun ler(json: String, deslocamento: Long, saida: MutableList<Legenda>) {
        val palavras = JSONObject(json).optJSONArray("result") ?: return
        (0 until palavras.length()).map { palavras.getJSONObject(it) }.chunked(4).forEach { grupo ->
            saida.add(
                Legenda(
                    deslocamento + (grupo.first().getDouble("start") * 1000).toLong(),
                    deslocamento + (grupo.last().getDouble("end") * 1000).toLong(),
                    grupo.joinToString(" ") { it.getString("word") }
                )
            )
        }
    }
}
