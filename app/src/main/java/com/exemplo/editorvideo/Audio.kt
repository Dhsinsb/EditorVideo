package com.exemplo.editorvideo

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/** Decodifica o áudio de um trecho do vídeo para PCM mono 16 kHz. */
object Audio {
    const val TAXA = 16000

    fun decodificar(ctx: Context, uri: Uri, inicioMs: Long, fimMs: Long, saida: (ShortArray) -> Unit) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val faixa = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
            } ?: return
            val formato = ex.getTrackFormat(faixa)
            ex.selectTrack(faixa)
            ex.seekTo(inicioMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val dec = MediaCodec.createDecoderByType(formato.getString(MediaFormat.KEY_MIME)!!)
            codec = dec
            dec.configure(formato, null, null, 0)
            dec.start()

            var taxa = formato.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var canais = formato.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var fimEntrada = false
            var posicao = 0.0

            while (true) {
                if (!fimEntrada) {
                    val i = dec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0 || ex.sampleTime > fimMs * 1000) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fimEntrada = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    taxa = dec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    canais = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val buf = dec.getOutputBuffer(o)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val pcm = buf.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val quadros = pcm.remaining() / canais
                    val passo = taxa.toDouble() / TAXA
                    val mono = ShortArray((quadros / passo).toInt() + 1)
                    var n = 0
                    while (posicao < quadros) {
                        val q = posicao.toInt()
                        val tempo = info.presentationTimeUs + q * 1_000_000L / taxa
                        if (tempo >= inicioMs * 1000 && tempo < fimMs * 1000) {
                            var soma = 0
                            for (c in 0 until canais) soma += pcm.get(q * canais + c)
                            mono[n++] = (soma / canais).toShort()
                        }
                        posicao += passo
                    }
                    posicao -= quadros
                    if (n > 0) saida(mono.copyOf(n))
                    dec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec?.release()
            ex.release()
        }
    }

    /** Devolve os trechos (ms) que têm som, cada um com seu volume médio. */
    fun trechosComSom(ctx: Context, uri: Uri, inicioMs: Long, fimMs: Long): List<Pair<LongRange, Double>> {
        val janela = TAXA * 30 / 1000 // 30 ms
        val volumes = mutableListOf<Double>()
        var soma = 0.0
        var n = 0
        decodificar(ctx, uri, inicioMs, fimMs) { bloco ->
            for (s in bloco) {
                soma += s.toDouble() * s
                if (++n == janela) {
                    volumes.add(Math.sqrt(soma / n))
                    soma = 0.0
                    n = 0
                }
            }
        }
        if (volumes.isEmpty()) return listOf(inicioMs..fimMs to 0.0)

        val alto = volumes.sorted()[(volumes.size * 0.95).toInt()]
        val limite = maxOf(alto * 0.12, 200.0)
        val trechos = mutableListOf<LongRange>()
        volumes.forEachIndexed { i, v ->
            if (v < limite) return@forEachIndexed
            val a = maxOf(inicioMs, inicioMs + i * 30L - 150)
            val b = minOf(fimMs, inicioMs + (i + 1) * 30L + 250)
            val ultimo = trechos.lastOrNull()
            // pausas curtas (< 300 ms) continuam no mesmo trecho
            if (ultimo != null && a - ultimo.last < 300) trechos[trechos.lastIndex] = ultimo.first..b
            else trechos.add(a..b)
        }
        return trechos.ifEmpty { listOf(inicioMs..fimMs) }.map { t ->
            val de = ((t.first - inicioMs) / 30).toInt().coerceIn(0, volumes.lastIndex)
            val ate = ((t.last - inicioMs) / 30).toInt().coerceIn(de, volumes.lastIndex)
            t to volumes.subList(de, ate + 1).average()
        }
    }
}
