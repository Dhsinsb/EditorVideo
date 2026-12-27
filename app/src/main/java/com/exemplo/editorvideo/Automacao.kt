package com.exemplo.editorvideo

import java.text.Normalizer

data class Estilo(
    val nome: String,
    val filtro: Filtro,
    val formato: String,
    val cortarSilencio: Boolean,
    val velocidade: Float = 1f,
    val maximoMs: Long? = null,
    val transicao: Boolean = false
)

val ESTILOS = listOf(
    Estilo("Cinematográfico", Filtro.CINEMA, "16:9", false, transicao = true),
    Estilo("Vlog", Filtro.VIVO, "16:9", true),
    Estilo("Documentário", Filtro.NENHUM, "16:9", false, transicao = true),
    Estilo("Gameplay", Filtro.VIVO, "16:9", true),
    Estilo("Shorts e Reels", Filtro.VIVO, "9:16", true, maximoMs = 60_000),
    Estilo("TikTok", Filtro.VIVO, "9:16", true, 1.1f, 60_000),
    Estilo("Viral", Filtro.VIVO, "9:16", true, 1.15f, 30_000),
    Estilo("Viagem", Filtro.QUENTE, "16:9", false, transicao = true),
    Estilo("Dramático", Filtro.DRAMA, "16:9", false, transicao = true)
)

/** Trecho candidato com o volume médio do seu áudio. */
data class Trecho(val clipe: Clipe, val energia: Double)

/**
 * Mantém os trechos de áudio mais forte até chegar à duração pedida, na ordem original.
 * Trechos longos são repartidos para que um vídeo contínuo também possa ser reduzido.
 */
fun escolherMelhores(trechos: List<Trecho>, alvoMs: Long): List<Clipe> {
    val pedacos = trechos.flatMap { t ->
        val c = t.clipe
        val tamanho = (4000 * c.velocidade).toLong()
        (c.inicioMs until c.fimMs step tamanho).map {
            Trecho(c.copy(inicioMs = it, fimMs = minOf(it + tamanho, c.fimMs)), t.energia)
        }
    }
    var resta = alvoMs
    val escolhidos = mutableMapOf<Int, Clipe>()
    for (i in pedacos.indices.sortedByDescending { pedacos[it].energia }) {
        if (resta < 500) break
        val c = pedacos[i].clipe
        val usado = if (c.duracaoMs <= resta) c else c.copy(fimMs = c.inicioMs + (resta * c.velocidade).toLong())
        escolhidos[i] = usado
        resta -= usado.duracaoMs
    }
    return escolhidos.toSortedMap().values.toList()
}

data class Pedido(
    val estilo: Estilo? = null,
    val duracaoMs: Long? = null,
    val cortarSilencio: Boolean = false,
    val melhores: Boolean = false,
    val legendas: Boolean = false
) {
    val vazio get() = this == Pedido()
}

/** Entende um conjunto fixo de palavras-chave em português. */
fun interpretar(comando: String): Pedido {
    val t = Normalizer.normalize(comando.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    fun tem(vararg p: String) = p.any { it in t }
    val segundos = Regex("(\\d+)\\s*(segundos?|seg\\b|s\\b)").find(t)?.groupValues?.get(1)?.toLong()
    val minutos = Regex("(\\d+)\\s*(minutos?|min\\b)").find(t)?.groupValues?.get(1)?.toLong()
    val nome = when {
        tem("cinema") -> "Cinematográfico"
        tem("documentario") -> "Documentário"
        tem("tiktok", "tik tok") -> "TikTok"
        tem("reels", "shorts") -> "Shorts e Reels"
        tem("viral", "dinamic") -> "Viral"
        tem("gameplay", "jogo") -> "Gameplay"
        tem("viagem") -> "Viagem"
        tem("dramatic") -> "Dramático"
        tem("vlog", "profissional") -> "Vlog"
        else -> null
    }
    return Pedido(
        estilo = ESTILOS.firstOrNull { it.nome == nome },
        duracaoMs = (((minutos ?: 0) * 60 + (segundos ?: 0)) * 1000).takeIf { it > 0 },
        cortarSilencio = tem("silencio", "pausa", "sem importancia", "desnecessari"),
        melhores = tem("melhores"),
        legendas = tem("legenda")
    )
}
