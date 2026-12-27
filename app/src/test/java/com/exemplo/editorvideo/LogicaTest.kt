package com.exemplo.editorvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicaTest {
    private val clipe = Clipe("a", 0, 10_000, 10_000)

    @Test fun dividirMantemDuracao() {
        val p = Projeto(listOf(clipe)).dividir(4000)
        assertEquals(2, p.clipes.size)
        assertEquals(10_000L, p.duracaoMs)
    }

    @Test fun legendaAcompanhaCorteEVelocidade() {
        val p = Projeto(
            listOf(clipe.copy(inicioMs = 2000, velocidade = 2f)),
            listOf(Palavra("a", 500, 900, "fora"), Palavra("a", 4000, 4500, "dentro"))
        )
        val linha = p.linhas().single()
        assertEquals("dentro", linha.texto)
        assertEquals(1000L, linha.inicioMs)
    }

    @Test fun editarLinha() {
        val p = Projeto(listOf(clipe), listOf(Palavra("a", 1000, 2000, "oi")))
        assertEquals("olá mundo", p.editarLinha(p.linhas()[0], "olá mundo").linhas()[0].texto)
    }

    @Test fun melhoresRespeitaDuracaoEOrdem() {
        val r = escolherMelhores(listOf(Trecho(clipe, 1.0), Trecho(clipe.copy(uri = "b"), 5.0)), 6000)
        assertEquals(6000L, r.sumOf { it.duracaoMs })
        assertTrue(r.all { it.uri == "b" })
        assertEquals(r.sortedBy { it.inicioMs }, r)
    }

    @Test fun comandos() {
        assertEquals(30_000L, interpretar("Faça um vídeo de 30 segundos").duracaoMs)
        assertEquals("Cinematográfico", interpretar("Deixe mais cinematográfico").estilo?.nome)
        assertTrue(interpretar("Coloque legendas modernas").legendas)
        assertTrue(interpretar("Remova os momentos sem importância").cortarSilencio)
        assertTrue(interpretar("bom dia").vazio)
    }
}
