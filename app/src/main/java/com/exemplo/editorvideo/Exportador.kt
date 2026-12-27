package com.exemplo.editorvideo

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import java.io.File

data class Saida(val lado: Int, val fps: Int, val bitrate: Int)

/** Texto de legenda com o estilo escolhido; [atual] é a palavra destacada. */
fun formatarTexto(texto: String, atual: Int, estilo: Int, tamanho: Int): SpannableString {
    val s = SpannableString(texto)
    val f = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
    s.setSpan(AbsoluteSizeSpan(tamanho), 0, s.length, f)
    s.setSpan(ForegroundColorSpan(if (estilo == 1) Color.BLACK else Color.WHITE), 0, s.length, f)
    val fundo = when (estilo) {
        1 -> 0xFFFFD60A.toInt()
        2 -> 0x33000000
        else -> 0xAA000000.toInt()
    }
    s.setSpan(BackgroundColorSpan(fundo), 0, s.length, f)
    if (atual >= 0 && estilo != 1) {
        val palavra = Regex("\\S+").findAll(texto).elementAtOrNull(atual)
        if (palavra != null) {
            s.setSpan(ForegroundColorSpan(0xFFFFD60A.toInt()), palavra.range.first, palavra.range.last + 1, f)
        }
    }
    return s
}

fun quebrar(texto: String, largura: Int = 24): String =
    texto.split(" ").fold(mutableListOf("")) { l, p ->
        if (l.last().isNotEmpty() && l.last().length + p.length + 1 > largura) l.add(p)
        else l[l.lastIndex] = (l.last() + " " + p).trim()
        l
    }.joinToString("\n")

private class Texto(altura: Float, private val conteudo: (Long) -> SpannableString) : TextOverlay() {
    private val posicao = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, altura).build()
    override fun getText(presentationTimeUs: Long) = conteudo(presentationTimeUs / 1000)
    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = posicao
}

/** Converte o tempo dos quadros de um clipe em tempo da linha do tempo. */
private class Relogio(private val inicioDoClipeUs: Long) {
    private var primeiroUs: Long? = null
    fun linhaDoTempoMs(us: Long): Long {
        val primeiro = primeiroUs ?: us.also { primeiroUs = it }
        return (inicioDoClipeUs + us - primeiro) / 1000
    }
}

/** Escurece a imagem por um instante em cada corte. */
private class Transicao(private val relogio: Relogio, private val cortesMs: List<Long>) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val ms = relogio.linhaDoTempoMs(presentationTimeUs)
        val distancia = cortesMs.minOfOrNull { Math.abs(it - ms) } ?: 1000L
        val v = (distancia / 250f).coerceIn(0f, 1f)
        return floatArrayOf(v, 0f, 0f, 0f, 0f, v, 0f, 0f, 0f, 0f, v, 0f, 0f, 0f, 0f, 1f)
    }
}

class Exportador(private val ctx: Context) {
    private var transformer: Transformer? = null
    private val principal = Handler(ctx.mainLooper)

    private fun volume(ganho: Float) = ChannelMixingAudioProcessor().apply {
        for (canais in 1..2) {
            putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(canais, 2).scaleBy(ganho))
        }
    }

    private fun cores(f: Filtro): List<Effect> = buildList<Effect> {
        if (f.brilho != 0f) add(Brightness(f.brilho))
        if (f.contraste != 0f) add(Contrast(f.contraste))
        if (f.saturacao != 0f) add(HslAdjustment.Builder().adjustSaturation(f.saturacao).build())
        if (f.calor != 0f) add(RgbAdjustment.Builder().setRedScale(1 + f.calor).setBlueScale(1 - f.calor).build())
    }

    fun progresso(): Int {
        val h = ProgressHolder()
        val estado = transformer?.getProgress(h)
        return if (estado == Transformer.PROGRESS_STATE_AVAILABLE) h.progress else 0
    }

    fun cancelar() {
        transformer?.cancel()
        transformer = null
    }

    /** Deve ser chamado na thread principal. */
    fun exportar(p: Projeto, saida: Saida, aoTerminar: (String) -> Unit) {
        val (largura, altura) = when (p.formato) {
            "16:9" -> saida.lado * 16 / 9 to saida.lado
            "1:1" -> saida.lado to saida.lado
            else -> saida.lado to saida.lado * 16 / 9
        }
        val tela = Presentation.createForWidthAndHeight(
            largura, altura,
            if (p.preencher) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT
        )
        val fonte = saida.lado / 16
        val vazio = SpannableString(" ")
        val titulo = if (p.titulo.isBlank()) null else formatarTexto(quebrar(p.titulo), -1, 0, fonte)
        val linhas = p.linhas()
        val cortes = if (p.transicao) (1 until p.clipes.size).map { p.inicioDoClipe(it) } else emptyList()
        val videos = p.clipes.mapIndexed { indice, c ->
            val item = MediaItem.Builder()
                .setUri(Uri.parse(c.uri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.inicioMs)
                        .setEndPositionMs(c.fimMs)
                        .build()
                ).build()
            val audio = mutableListOf<AudioProcessor>()
            val video = mutableListOf<Effect>()
            if (c.velocidade != 1f) {
                audio.add(SonicAudioProcessor().apply { setSpeed(c.velocidade) })
                video.add(SpeedChangeEffect(c.velocidade))
            }
            audio.add(volume(c.volume))
            video.addAll(cores(c.filtro))
            video.add(tela)
            val relogio = Relogio(p.inicioDoClipe(indice) * 1000)
            if (cortes.isNotEmpty()) video.add(Transicao(relogio, cortes))
            val textos = mutableListOf<TextureOverlay>()
            if (titulo != null) textos.add(Texto(0.7f) { titulo })
            if (linhas.isNotEmpty()) textos.add(Texto(-0.65f) { tempoMs ->
                val ms = relogio.linhaDoTempoMs(tempoMs * 1000)
                val l = linhas.firstOrNull { ms >= it.inicioMs && ms <= it.fimMs }
                if (l == null) vazio
                else formatarTexto(quebrar(l.texto), l.palavraEm(ms), p.estiloLegenda, fonte)
            })
            if (textos.isNotEmpty()) video.add(OverlayEffect(ImmutableList.copyOf(textos)))
            video.add(FrameDropEffect.createDefaultFrameDropEffect(saida.fps.toFloat()))
            EditedMediaItem.Builder(item).setEffects(Effects(audio, video)).build()
        }
        val sequencias = mutableListOf(EditedMediaItemSequence.Builder(videos).build())
        p.musica?.let {
            val trilha = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(it)))
                .setRemoveVideo(true)
                .setEffects(Effects(listOf<AudioProcessor>(volume(p.volumeMusica)), emptyList()))
                .build()
            sequencias.add(EditedMediaItemSequence.Builder(listOf(trilha)).setIsLooping(true).build())
        }

        val composicao = Composition.Builder(sequencias).experimentalSetForceAudioTrack(true)

        val temp = File(ctx.cacheDir, "saida.mp4")
        temp.delete()
        val codificador = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(saida.bitrate).build())
            .build()
        val t = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(codificador)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    Thread {
                        val msg = runCatching { salvar(temp) }.getOrElse { "Erro ao salvar: ${it.message}" }
                        principal.post { aoTerminar(msg) }
                    }.start()
                }

                override fun onError(
                    composition: Composition, exportResult: ExportResult, exportException: ExportException
                ) {
                    transformer = null
                    temp.delete()
                    aoTerminar("Erro ao exportar: ${exportException.errorCodeName}")
                }
            })
            .build()
        transformer = t
        t.start(composicao.build(), temp.absolutePath)
    }

    private fun salvar(arquivo: File): String {
        val dados = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "editado_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/EditorVideo")
        }
        val destino = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, dados)
            ?: error("sem acesso à galeria")
        ctx.contentResolver.openOutputStream(destino)!!.use { s -> arquivo.inputStream().use { it.copyTo(s) } }
        arquivo.delete()
        return "Pronto! O vídeo está na galeria, em Filmes/EditorVideo."
    }
}
