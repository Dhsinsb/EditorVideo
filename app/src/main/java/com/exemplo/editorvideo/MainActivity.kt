package com.exemplo.editorvideo

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {
    private var projeto = Projeto()
    private var nome = "Projeto 1"
    private val desfazer = ArrayDeque<Projeto>()
    private val refazer = ArrayDeque<Projeto>()
    private var selecionado = 0
    private var ocupado = false

    private lateinit var player: ExoPlayer
    private lateinit var musica: ExoPlayer
    private lateinit var exportador: Exportador
    private lateinit var timeline: Timeline
    private lateinit var tempo: TextView
    private lateinit var status: TextView
    private lateinit var tocar: TextView
    private lateinit var tituloView: TextView
    private lateinit var legendaView: TextView
    private lateinit var barra: LinearLayout
    private lateinit var topo: LinearLayout
    private val relogio = Handler(Looper.getMainLooper())

    private val pegarVideos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val novos = uris.mapNotNull { uri ->
            guardarAcesso(uri)
            val d = duracaoMs(uri)
            if (d > 0) Clipe(uri.toString(), 0, d, d) else null
        }
        if (novos.isNotEmpty()) mudar(projeto.copy(clipes = projeto.clipes + novos))
    }

    private val pegarMusica = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            guardarAcesso(uri)
            mudar(projeto.copy(musica = uri.toString()))
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun chip(texto: String, cor: Int = 0xFF1F1F29.toInt(), acao: () -> Unit) = TextView(this).apply {
        text = texto
        setTextColor(-1)
        textSize = 14f
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply {
            setColor(cor)
            cornerRadius = dp(14).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
        setOnClickListener { if (!ocupado) acao() }
    }

    private fun sobreposto(gravidade: Int) = TextView(this).apply {
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        layoutParams = FrameLayout.LayoutParams(-2, -2, gravidade or Gravity.CENTER_HORIZONTAL)
            .apply { setMargins(0, dp(24), 0, dp(24)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        musica = ExoPlayer.Builder(this).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
        exportador = Exportador(applicationContext)

        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0E0E13.toInt())
            fitsSystemWindows = true
        }
        topo = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        topo.addView(chip("Projetos") { menuProjetos() })
        topo.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topo.addView(chip("↶") { voltar(desfazer, refazer) })
        topo.addView(chip("↷") { voltar(refazer, desfazer) })
        topo.addView(chip("Exportar", 0xFF7C3AED.toInt()) { menuExportar() })
        raiz.addView(topo)

        val previa = FrameLayout(this)
        val tela = PlayerView(this)
        tela.player = player
        tela.useController = false
        previa.addView(tela)
        tituloView = sobreposto(Gravity.TOP)
        legendaView = sobreposto(Gravity.BOTTOM)
        previa.addView(tituloView)
        previa.addView(legendaView)
        raiz.addView(previa, LinearLayout.LayoutParams(-1, 0, 1f))

        val controles = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tocar = chip("▶") { alternar() }
        tempo = TextView(this).apply {
            setTextColor(-1)
            typeface = Typeface.MONOSPACE
        }
        status = TextView(this).apply {
            setTextColor(0xFFB4B4C4.toInt())
            setPadding(dp(12), 0, dp(8), 0)
            textSize = 13f
        }
        controles.addView(tocar)
        controles.addView(tempo)
        controles.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        raiz.addView(controles)

        timeline = Timeline(this)
        timeline.aoTocar = { irPara(it) }
        raiz.addView(
            timeline,
            LinearLayout.LayoutParams(-1, dp(64)).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) }
        )

        barra = LinearLayout(this)
        fun ferramenta(t: String, a: () -> Unit) = barra.addView(chip(t, acao = a))
        ferramenta("＋ Vídeos") { pegarVideos.launch(arrayOf("video/*")) }
        ferramenta("✨ Auto") { menuEstilos() }
        ferramenta("💬 Comando") {
            pedirTexto("O que você quer?", "ex.: vídeo de 30 segundos com legendas", "") { executar(interpretar(it)) }
        }
        ferramenta("Dividir") { dividir() }
        ferramenta("Excluir") { excluir() }
        ferramenta("Duplicar") { duplicar() }
        ferramenta("◀ Mover") { mover(-1) }
        ferramenta("Mover ▶") { mover(1) }
        ferramenta("Velocidade") { menuVelocidade() }
        ferramenta("Filtros") {
            escolher("Filtro", Filtro.values().map { it.nome }) { i -> noClipe { it.copy(filtro = Filtro.values()[i]) } }
        }
        ferramenta("Volume") { menuVolume() }
        ferramenta("Texto") {
            pedirTexto("Texto no topo", "", projeto.titulo) { mudar(projeto.copy(titulo = it)) }
        }
        ferramenta("Legendas") { menuLegendas() }
        ferramenta("Música") { menuMusica() }
        ferramenta("Formato") { menuFormato() }
        val rolagem = HorizontalScrollView(this)
        rolagem.addView(barra)
        raiz.addView(rolagem)
        setContentView(raiz)

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = ajustarClipe()
            override fun onPlayerError(error: PlaybackException) {
                status.text = "Não consegui reproduzir este arquivo (${error.errorCodeName})."
            }
        })

        val ultimo = Armazem.listar(this).firstOrNull()
        if (ultimo != null) abrir(ultimo) else atualizar(0)
        relogio.post(object : Runnable {
            override fun run() {
                desenharTempo()
                relogio.postDelayed(this, 100)
            }
        })
    }

    override fun onStop() {
        super.onStop()
        player.pause()
        musica.pause()
    }

    override fun onDestroy() {
        relogio.removeCallbacksAndMessages(null)
        exportador.cancelar()
        player.release()
        musica.release()
        super.onDestroy()
    }

    // ---------- estado ----------

    private fun mudar(novo: Projeto) {
        if (novo == projeto) return
        val posicao = posicaoMs()
        desfazer.addLast(projeto)
        if (desfazer.size > 50) desfazer.removeFirst()
        refazer.clear()
        projeto = novo
        atualizar(posicao)
    }

    private fun voltar(de: ArrayDeque<Projeto>, para: ArrayDeque<Projeto>) {
        val anterior = de.removeLastOrNull() ?: return
        val posicao = posicaoMs()
        para.addLast(projeto)
        projeto = anterior
        atualizar(posicao)
    }

    private fun atualizar(posicao: Long) {
        Armazem.salvar(this, nome, projeto)
        selecionado = selecionado.coerceIn(0, maxOf(0, projeto.clipes.lastIndex))
        player.pause()
        player.setMediaItems(projeto.clipes.map { c ->
            MediaItem.Builder()
                .setUri(Uri.parse(c.uri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(c.inicioMs)
                        .setEndPositionMs(c.fimMs)
                        .build()
                ).build()
        })
        player.prepare()
        val trilha = projeto.musica
        if (trilha == null) musica.clearMediaItems()
        else {
            musica.setMediaItem(MediaItem.fromUri(Uri.parse(trilha)))
            musica.volume = projeto.volumeMusica.coerceAtMost(1f)
            musica.prepare()
        }
        musica.pause()
        timeline.projeto = projeto
        irPara(posicao.coerceAtMost(projeto.duracaoMs))
        status.text = if (projeto.clipes.isEmpty()) "Toque em ＋ Vídeos para começar." else nome
    }

    private fun irPara(ms: Long) {
        val local = projeto.localizar(ms)
        if (local == null) {
            timeline.posicaoMs = 0
            return
        }
        val (i, dentro) = local
        player.seekTo(i, (dentro * projeto.clipes[i].velocidade).toLong())
        if (musica.duration > 0) musica.seekTo(ms % musica.duration)
        selecionado = i
        timeline.selecionado = i
        ajustarClipe()
    }

    private fun ajustarClipe() {
        val c = projeto.clipes.getOrNull(player.currentMediaItemIndex) ?: return
        player.setPlaybackSpeed(c.velocidade)
        player.volume = c.volume.coerceAtMost(1f)
    }

    private fun posicaoMs(): Long {
        val c = projeto.clipes.getOrNull(player.currentMediaItemIndex) ?: return 0
        return projeto.inicioDoClipe(player.currentMediaItemIndex) + (player.currentPosition / c.velocidade).toLong()
    }

    private fun alternar() {
        if (projeto.clipes.isEmpty()) return
        if (player.isPlaying) {
            player.pause()
            musica.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) irPara(0)
            player.play()
            if (projeto.musica != null) musica.play()
        }
    }

    private fun desenharTempo() {
        val ms = posicaoMs()
        fun f(v: Long) = "%d:%02d".format(v / 60000, v / 1000 % 60)
        tempo.text = "${f(ms)} / ${f(projeto.duracaoMs)}"
        tocar.text = if (player.isPlaying) "❚❚" else "▶"
        if (player.playbackState == Player.STATE_ENDED) musica.pause()
        timeline.posicaoMs = ms
        if (player.isPlaying) {
            selecionado = player.currentMediaItemIndex
            timeline.selecionado = selecionado
        }
        tituloView.text =
            if (projeto.titulo.isBlank()) "" else formatarTexto(quebrar(projeto.titulo), -1, 0, dp(18))
        val linha = projeto.linhas().firstOrNull { ms >= it.inicioMs && ms <= it.fimMs }
        legendaView.text = if (linha == null) "" else
            formatarTexto(quebrar(linha.texto), linha.palavraEm(ms), projeto.estiloLegenda, dp(18))
    }

    // ---------- ferramentas ----------

    private fun noClipe(f: (Clipe) -> Clipe) {
        val c = projeto.clipes.getOrNull(selecionado)
        if (c == null) {
            avisar("Adicione um vídeo primeiro.")
            return
        }
        mudar(projeto.copy(clipes = projeto.clipes.toMutableList().also { it[selecionado] = f(c) }))
    }

    private fun dividir() {
        val novo = projeto.dividir(posicaoMs())
        if (novo == projeto) avisar("Posicione o cursor no meio de um clipe.") else mudar(novo)
    }

    private fun excluir() {
        if (selecionado !in projeto.clipes.indices) return
        mudar(projeto.copy(clipes = projeto.clipes.filterIndexed { i, _ -> i != selecionado }))
    }

    private fun duplicar() {
        val c = projeto.clipes.getOrNull(selecionado) ?: return
        mudar(projeto.copy(clipes = projeto.clipes.toMutableList().also { it.add(selecionado, c) }))
    }

    private fun mover(passo: Int) {
        val origem = selecionado
        val destino = origem + passo
        if (origem !in projeto.clipes.indices || destino !in projeto.clipes.indices) return
        val lista = projeto.clipes.toMutableList()
        java.util.Collections.swap(lista, origem, destino)
        val novo = projeto.copy(clipes = lista)
        mudar(novo)
        irPara(novo.inicioDoClipe(destino))
    }

    private fun menuVelocidade() {
        val v = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 4f)
        escolher("Velocidade do clipe", v.map { "${it}x" }) { i -> noClipe { it.copy(velocidade = v[i]) } }
    }

    private fun menuVolume() {
        val v = listOf(0f, 0.25f, 0.5f, 0.75f, 1f, 1.5f)
        escolher("Volume do clipe", v.map { "${(it * 100).toInt()}%" }) { i -> noClipe { it.copy(volume = v[i]) } }
    }

    private fun menuMusica() {
        val v = listOf(0.1f, 0.25f, 0.5f, 1f)
        val opcoes = listOf("Escolher arquivo") + v.map { "Volume ${(it * 100).toInt()}%" } + "Remover"
        escolher("Música", opcoes) { i ->
            when (i) {
                0 -> pegarMusica.launch(arrayOf("audio/*"))
                v.size + 1 -> mudar(projeto.copy(musica = null))
                else -> mudar(projeto.copy(volumeMusica = v[i - 1]))
            }
        }
    }

    private fun menuFormato() {
        val f = listOf("9:16", "16:9", "1:1")
        val opcoes = listOf(
            "Vertical 9:16", "Horizontal 16:9", "Quadrado 1:1",
            if (projeto.preencher) "Mostrar o quadro inteiro" else "Preencher a tela (corta as bordas)",
            if (projeto.transicao) "Tirar transições" else "Transição escurecer nos cortes"
        )
        escolher("Formato e imagem", opcoes) { i ->
            mudar(
                when (i) {
                    3 -> projeto.copy(preencher = !projeto.preencher)
                    4 -> projeto.copy(transicao = !projeto.transicao)
                    else -> projeto.copy(formato = f[i])
                }
            )
            avisar("Formato ${projeto.formato}. O resultado aparece na exportação.")
        }
    }

    private fun menuLegendas() {
        val opcoes = listOf(
            "Gerar automaticamente", "Editar texto",
            "Estilo: caixa escura", "Estilo: amarelo", "Estilo: leve", "Apagar"
        )
        escolher("Legendas", opcoes) { i ->
            when (i) {
                0 -> executar(Pedido(legendas = true))
                1 -> editarLegendas()
                5 -> mudar(projeto.copy(palavras = emptyList()))
                else -> mudar(projeto.copy(estiloLegenda = i - 2))
            }
        }
    }

    private fun editarLegendas() {
        val linhas = projeto.linhas()
        if (linhas.isEmpty()) {
            avisar("Gere as legendas primeiro.")
            return
        }
        escolher("Toque para corrigir", linhas.map { it.texto }) { i ->
            pedirTexto("Corrigir legenda", "", linhas[i].texto) { mudar(projeto.editarLinha(linhas[i], it)) }
        }
    }

    // ---------- automação ----------

    private fun menuEstilos() {
        escolher("Editar sozinho com o estilo", listOf("Só remover silêncios") + ESTILOS.map { it.nome }) { i ->
            executar(if (i == 0) Pedido(cortarSilencio = true) else Pedido(estilo = ESTILOS[i - 1]))
        }
    }

    private fun executar(pedido: Pedido) {
        if (pedido.vazio) {
            avisar("Não entendi. Fale de estilo, duração, silêncios, melhores momentos ou legendas.")
            return
        }
        if (projeto.clipes.isEmpty()) {
            avisar("Adicione um vídeo primeiro.")
            return
        }
        val base = projeto
        travar(true)
        avisar("Analisando...")
        val ctx = applicationContext
        Thread {
            val resultado = runCatching {
                val editado = Editor.aplicar(ctx, base, pedido)
                if (!pedido.legendas) editado
                else editado.copy(palavras = Legendas.gerar(ctx, editado.clipes) { m -> runOnUiThread { avisar(m) } })
            }
            runOnUiThread {
                if (!isDestroyed) {
                    travar(false)
                    resultado.onSuccess {
                        mudar(it)
                        avisar("Pronto: ${it.clipes.size} clipes, ${it.duracaoMs / 1000} s. Use ↶ para desfazer.")
                        if (pedido.legendas) {
                            val n = it.linhas().size
                            mensagem(
                                if (n == 0) "Nenhuma fala foi reconhecida neste vídeo."
                                else "$n linhas de legenda criadas. Toque em ▶ para conferir."
                            )
                        }
                    }.onFailure {
                        avisar("Erro: ${it.message}")
                        mensagem("Não deu certo: ${it.javaClass.simpleName}: ${it.message}")
                    }
                }
            }
        }.start()
    }

    // ---------- exportação ----------

    private fun menuExportar() {
        if (projeto.clipes.isEmpty()) {
            avisar("Adicione um vídeo primeiro.")
            return
        }
        val lados = listOf(720, 1080)
        val taxas = listOf(24, 30, 60)
        escolher("Resolução", lados.map { "${it}p" }) { r ->
            escolher("Quadros por segundo (no máximo o do original)", taxas.map { "$it fps" }) { f ->
                escolher("Qualidade", listOf("Menor arquivo", "Equilibrada", "Alta")) { q ->
                    val base = if (lados[r] == 720) 5_000_000 else 10_000_000
                    val bitrate = (base * listOf(0.6, 1.0, 1.6)[q]).toInt()
                    exportar(Saida(lados[r], taxas[f], bitrate))
                }
            }
        }
    }

    private fun exportar(saida: Saida) {
        player.pause()
        musica.pause()
        travar(true)
        val dialogo = AlertDialog.Builder(this)
            .setTitle("Exportando")
            .setMessage("0% — mantenha o app aberto.")
            .setCancelable(false)
            .setNegativeButton("Cancelar") { _, _ ->
                exportador.cancelar()
                travar(false)
                avisar("Exportação cancelada.")
            }
            .show()
        relogio.post(object : Runnable {
            override fun run() {
                if (!dialogo.isShowing) return
                dialogo.setMessage("${exportador.progresso()}% — mantenha o app aberto.")
                relogio.postDelayed(this, 500)
            }
        })
        fun fim(msg: String) {
            if (isDestroyed) return
            dialogo.dismiss()
            travar(false)
            avisar(msg)
            AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
        }
        try {
            exportador.exportar(projeto, saida) { fim(it) }
        } catch (e: Exception) {
            fim("Erro: ${e.message}")
        }
    }

    // ---------- projetos e utilidades ----------

    private fun menuProjetos() {
        val nomes = Armazem.listar(this)
        escolher("Projetos", listOf("＋ Novo projeto") + nomes) { i ->
            if (i == 0) {
                var n = 1
                while ("Projeto $n" in nomes) n++
                nome = "Projeto $n"
                projeto = Projeto()
                desfazer.clear()
                refazer.clear()
                atualizar(0)
            } else abrir(nomes[i - 1])
        }
    }

    private fun abrir(n: String) {
        nome = n
        projeto = Armazem.abrir(this, n) ?: Projeto()
        desfazer.clear()
        refazer.clear()
        atualizar(0)
    }

    private fun travar(sim: Boolean) {
        ocupado = sim
        timeline.isEnabled = !sim
        barra.alpha = if (sim) 0.4f else 1f
        topo.alpha = barra.alpha
        if (sim) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun avisar(msg: String) {
        status.text = msg
    }

    private fun mensagem(texto: String) {
        AlertDialog.Builder(this).setMessage(texto).setPositiveButton("OK", null).show()
    }

    private fun escolher(titulo: String, opcoes: List<String>, acao: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(titulo)
            .setItems(opcoes.toTypedArray()) { _, i -> acao(i) }
            .show()
    }

    private fun pedirTexto(titulo: String, dica: String, atual: String, acao: (String) -> Unit) {
        val campo = EditText(this)
        campo.hint = dica
        campo.setText(atual)
        AlertDialog.Builder(this).setTitle(titulo).setView(campo)
            .setPositiveButton("OK") { _, _ -> acao(campo.text.toString().trim()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun guardarAcesso(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun duracaoMs(uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(this, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            r.release()
        }
    }
}
