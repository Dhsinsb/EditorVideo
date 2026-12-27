package com.exemplo.editorvideo

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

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

    /** Reconhece a fala de cada vídeo usado no projeto (tempo do vídeo original). */
    fun gerar(ctx: Context, clipes: List<Clipe>, aviso: (String) -> Unit): List<Palavra> {
        val resultado = mutableListOf<Palavra>()
        val videos = clipes.groupBy { it.uri }
        Model(pastaModelo(ctx, aviso).absolutePath).use { modelo ->
            videos.entries.forEachIndexed { i, (uri, partes) ->
                aviso("Ouvindo o vídeo ${i + 1} de ${videos.size}...")
                val inicio = partes.minOf { it.inicioMs }
                val fim = partes.maxOf { it.fimMs }
                Recognizer(modelo, Audio.TAXA.toFloat()).use { rec ->
                    rec.setWords(true)
                    Audio.decodificar(ctx, Uri.parse(uri), inicio, fim) { bloco ->
                        if (rec.acceptWaveForm(bloco, bloco.size)) ler(rec.result, uri, inicio, resultado)
                    }
                    ler(rec.finalResult, uri, inicio, resultado)
                }
            }
        }
        return resultado
    }

    private fun ler(json: String, uri: String, base: Long, saida: MutableList<Palavra>) {
        val palavras = JSONObject(json).optJSONArray("result") ?: return
        for (i in 0 until palavras.length()) {
            val p = palavras.getJSONObject(i)
            saida.add(
                Palavra(
                    uri,
                    base + (p.getDouble("start") * 1000).toLong(),
                    base + (p.getDouble("end") * 1000).toLong(),
                    p.getString("word")
                )
            )
        }
    }
}
