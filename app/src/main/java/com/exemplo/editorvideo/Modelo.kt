package com.exemplo.editorvideo

enum class Filtro(val nome: String, val brilho: Float, val contraste: Float, val saturacao: Float, val calor: Float) {
    NENHUM("Original", 0f, 0f, 0f, 0f),
    VIVO("Vivo", 0.02f, 0.12f, 25f, 0f),
    CINEMA("Cinema", -0.03f, 0.18f, -12f, 0.08f),
    QUENTE("Quente", 0.02f, 0.05f, 10f, 0.12f),
    FRIO("Frio", 0f, 0.05f, 0f, -0.12f),
    DRAMA("Dramático", -0.04f, 0.3f, -35f, 0f),
    PB("Preto e branco", 0f, 0.1f, -100f, 0f),
    CLARO("Clarear", 0.12f, 0.05f, 5f, 0f)
}

data class Clipe(
    val uri: String,
    val inicioMs: Long,
    val fimMs: Long,
    val totalMs: Long,
    val velocidade: Float = 1f,
    val volume: Float = 1f,
    val filtro: Filtro = Filtro.NENHUM
) {
    val duracaoMs: Long get() = ((fimMs - inicioMs) / velocidade).toLong()
}

/** Palavra reconhecida, no tempo do vídeo original. */
data class Palavra(val uri: String, val inicioMs: Long, val fimMs: Long, val texto: String)

/** Linha de legenda já posicionada na linha do tempo. */
data class Linha(val palavras: List<Palavra>, val inicios: List<Long>, val fimMs: Long) {
    val inicioMs: Long get() = inicios.first()
    val texto: String get() = palavras.joinToString(" ") { it.texto }
    fun palavraEm(ms: Long): Int = inicios.indexOfLast { ms >= it }.coerceAtLeast(0)
}

data class Projeto(
    val clipes: List<Clipe> = emptyList(),
    val palavras: List<Palavra> = emptyList(),
    val musica: String? = null,
    val volumeMusica: Float = 0.25f,
    val titulo: String = "",
    val estiloLegenda: Int = 0,
    val formato: String = "9:16",
    val preencher: Boolean = false,
    val transicao: Boolean = false
) {
    val duracaoMs: Long get() = clipes.sumOf { it.duracaoMs }

    fun inicioDoClipe(indice: Int): Long = clipes.take(indice).sumOf { it.duracaoMs }

    /** Índice do clipe e posição dentro dele (tempo da linha do tempo). */
    fun localizar(ms: Long): Pair<Int, Long>? {
        var resto = ms.coerceAtLeast(0)
        clipes.forEachIndexed { i, c ->
            if (resto < c.duracaoMs || i == clipes.lastIndex) return i to resto.coerceAtMost(c.duracaoMs)
            resto -= c.duracaoMs
        }
        return null
    }

    fun dividir(ms: Long): Projeto {
        val (i, dentro) = localizar(ms) ?: return this
        val c = clipes[i]
        val corte = c.inicioMs + (dentro * c.velocidade).toLong()
        if (corte - c.inicioMs < 100 || c.fimMs - corte < 100) return this
        val nova = clipes.toMutableList()
        nova[i] = c.copy(fimMs = corte)
        nova.add(i + 1, c.copy(inicioMs = corte))
        return copy(clipes = nova)
    }

    fun linhas(porLinha: Int = 4): List<Linha> {
        val saida = mutableListOf<Linha>()
        var base = 0L
        for (c in clipes) {
            palavras.filter { it.uri == c.uri && (it.inicioMs + it.fimMs) / 2 in c.inicioMs until c.fimMs }
                .sortedBy { it.inicioMs }
                .chunked(porLinha)
                .forEach { grupo ->
                    fun naLinha(t: Long) = base + ((t.coerceIn(c.inicioMs, c.fimMs) - c.inicioMs) / c.velocidade).toLong()
                    saida.add(Linha(grupo, grupo.map { naLinha(it.inicioMs) }, naLinha(grupo.last().fimMs)))
                }
            base += c.duracaoMs
        }
        return saida
    }

    /** Troca o texto de uma linha, redistribuindo o tempo entre as novas palavras. */
    fun editarLinha(linha: Linha, texto: String): Projeto {
        val novas = texto.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val inicio = linha.palavras.first().inicioMs
        val fim = linha.palavras.last().fimMs
        val uri = linha.palavras.first().uri
        val passo = if (novas.isEmpty()) 0 else (fim - inicio) / novas.size
        val criadas = novas.mapIndexed { i, t -> Palavra(uri, inicio + i * passo, inicio + (i + 1) * passo, t) }
        return copy(palavras = palavras - linha.palavras.toSet() + criadas)
    }
}
