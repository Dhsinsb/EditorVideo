package com.exemplo.editorvideo

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import java.io.File

/** Texto desenhado sobre o vídeo; o conteúdo pode mudar conforme o tempo. */
private class Texto(private val altura: Float, private val conteudo: (Long) -> String) : TextOverlay() {
    private val posicao = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, altura)
        .build()

    override fun getText(presentationTimeUs: Long): SpannableString {
        val t = conteudo(presentationTimeUs / 1000)
        if (t.isBlank()) return SpannableString(" ")
        val linhas = t.split(" ").fold(mutableListOf("")) { l, p ->
            if ((l.last() + " " + p).length > 26 && l.last().isNotEmpty()) l.add(p)
            else l[l.lastIndex] = (l.last() + " " + p).trim()
            l
        }.joinToString("\n")
        return SpannableString(linhas).apply {
            val f = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            setSpan(AbsoluteSizeSpan(48), 0, length, f)
            setSpan(ForegroundColorSpan(Color.WHITE), 0, length, f)
            setSpan(BackgroundColorSpan(0xAA000000.toInt()), 0, length, f)
        }
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = posicao
}

object Exportador {
    private fun volume(ganho: Float) = ChannelMixingAudioProcessor().apply {
        for (canais in 1..2) {
            putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(canais, 2).scaleBy(ganho))
        }
    }

    /** Deve ser chamado na thread principal. */
    fun exportar(
        ctx: Context,
        clipes: List<Clipe>,
        musica: Uri?,
        titulo: String,
        legendas: List<Legenda>,
        aoTerminar: (String) -> Unit
    ) {
        val tela = Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT)
        val videos = clipes.map { c ->
            val item = MediaItem.Builder()
                .setUri(c.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.inicioMs)
                        .setEndPositionMs(c.fimMs)
                        .build()
                ).build()
            EditedMediaItem.Builder(item)
                .setEffects(Effects(emptyList(), listOf(tela)))
                .build()
        }
        val sequencias = mutableListOf(EditedMediaItemSequence.Builder(videos).build())
        if (musica != null) {
            val trilha = EditedMediaItem.Builder(MediaItem.fromUri(musica))
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(volume(0.25f)), emptyList()))
                .build()
            sequencias.add(EditedMediaItemSequence.Builder(listOf(trilha)).setIsLooping(true).build())
        }

        val textos = mutableListOf<TextureOverlay>()
        if (titulo.isNotBlank()) textos.add(Texto(0.7f) { titulo })
        if (legendas.isNotEmpty()) textos.add(Texto(-0.65f) { ms ->
            legendas.firstOrNull { ms >= it.inicioMs && ms <= it.fimMs }?.texto ?: ""
        })

        val composicao = Composition.Builder(sequencias)
        if (textos.isNotEmpty()) {
            composicao.setEffects(
                Effects(emptyList(), listOf(OverlayEffect(ImmutableList.copyOf(textos))))
            )
        }

        val temp = File(ctx.cacheDir, "saida.mp4")
        temp.delete()
        Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    Thread {
                        val msg = try {
                            salvar(ctx, temp)
                        } catch (e: Exception) {
                            "Erro ao salvar: ${e.message}"
                        }
                        android.os.Handler(ctx.mainLooper).post { aoTerminar(msg) }
                    }.start()
                }

                override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                    aoTerminar("Erro ao exportar: ${e.errorCodeName}")
                }
            })
            .build()
            .start(composicao.build(), temp.absolutePath)
    }

    private fun salvar(ctx: Context, arquivo: File): String {
        val dados = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "editado_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/EditorVideo")
        }
        val destino = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, dados)
            ?: error("sem acesso à galeria")
        ctx.contentResolver.openOutputStream(destino)!!.use { saida ->
            arquivo.inputStream().use { it.copyTo(saida) }
        }
        arquivo.delete()
        return "Pronto! O vídeo está em Filmes/EditorVideo."
    }
}
