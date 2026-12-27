package com.exemplo.editorvideo

import android.content.Context
import android.net.Uri

/** Aplica um pedido de edição automática ao projeto (roda fora da thread principal). */
object Editor {
    fun aplicar(ctx: Context, base: Projeto, pedido: Pedido): Projeto {
        val estilo = pedido.estilo
        val alvo = pedido.duracaoMs ?: estilo?.maximoMs ?: if (pedido.melhores) base.duracaoMs / 2 else null
        val cortar = pedido.cortarSilencio || estilo?.cortarSilencio == true

        var clipes = base.clipes
        if (estilo != null) clipes = clipes.map { it.copy(filtro = estilo.filtro, velocidade = estilo.velocidade) }

        val reduzir = alvo != null && clipes.sumOf { it.duracaoMs } > alvo
        if (cortar || reduzir) {
            var trechos = clipes.flatMap { c ->
                Audio.trechosComSom(ctx, Uri.parse(c.uri), c.inicioMs, c.fimMs).map { (faixa, energia) ->
                    Trecho(c.copy(inicioMs = faixa.first, fimMs = faixa.last), energia)
                }
            }
            // só reduzir a duração: mantém os clipes inteiros como candidatos
            if (!cortar) trechos = clipes.map { c ->
                Trecho(c, trechos.filter { it.clipe.uri == c.uri }.maxOfOrNull { it.energia } ?: 0.0)
            }
            clipes = if (alvo != null) escolherMelhores(trechos, alvo) else trechos.map { it.clipe }
        }

        if (estilo == null) return base.copy(clipes = clipes)
        return base.copy(
            clipes = clipes,
            formato = estilo.formato,
            preencher = estilo.formato == "9:16",
            transicao = estilo.transicao
        )
    }
}
