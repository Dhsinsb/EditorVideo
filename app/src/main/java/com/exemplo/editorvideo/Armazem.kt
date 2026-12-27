package com.exemplo.editorvideo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Salva e abre projetos em JSON no armazenamento privado do app. */
object Armazem {
    private fun pasta(ctx: Context) = File(ctx.filesDir, "projetos").apply { mkdirs() }

    fun listar(ctx: Context): List<String> =
        pasta(ctx).listFiles()?.sortedByDescending { it.lastModified() }?.map { it.nameWithoutExtension }
            ?: emptyList()

    fun salvar(ctx: Context, nome: String, p: Projeto) {
        val clipes = p.clipes.map {
            JSONObject().put("u", it.uri).put("i", it.inicioMs).put("f", it.fimMs).put("t", it.totalMs)
                .put("v", it.velocidade.toDouble()).put("s", it.volume.toDouble()).put("c", it.filtro.name)
        }
        val palavras = p.palavras.map {
            JSONObject().put("u", it.uri).put("i", it.inicioMs).put("f", it.fimMs).put("x", it.texto)
        }
        val j = JSONObject()
            .put("musica", p.musica ?: "")
            .put("volumeMusica", p.volumeMusica.toDouble())
            .put("titulo", p.titulo)
            .put("estiloLegenda", p.estiloLegenda)
            .put("formato", p.formato)
            .put("preencher", p.preencher)
            .put("transicao", p.transicao)
            .put("clipes", JSONArray(clipes))
            .put("palavras", JSONArray(palavras))
        val temp = File(ctx.cacheDir, "projeto.tmp")
        temp.writeText(j.toString())
        temp.renameTo(File(pasta(ctx), "$nome.json"))
    }

    fun abrir(ctx: Context, nome: String): Projeto? = runCatching {
        val j = JSONObject(File(pasta(ctx), "$nome.json").readText())
        fun itens(chave: String) = j.getJSONArray(chave).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        Projeto(
            clipes = itens("clipes").map {
                Clipe(
                    it.getString("u"), it.getLong("i"), it.getLong("f"), it.getLong("t"),
                    it.getDouble("v").toFloat(), it.getDouble("s").toFloat(), Filtro.valueOf(it.getString("c"))
                )
            },
            palavras = itens("palavras").map {
                Palavra(it.getString("u"), it.getLong("i"), it.getLong("f"), it.getString("x"))
            },
            musica = j.getString("musica").ifEmpty { null },
            volumeMusica = j.getDouble("volumeMusica").toFloat(),
            titulo = j.getString("titulo"),
            estiloLegenda = j.getInt("estiloLegenda"),
            formato = j.getString("formato"),
            preencher = j.getBoolean("preencher"),
            transicao = j.getBoolean("transicao")
        )
    }.getOrNull()
}
