package com.exemplo.editorvideo

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

data class Clipe(val uri: Uri, var inicioMs: Long, var fimMs: Long)

class MainActivity : ComponentActivity() {
    private val clipes = mutableListOf<Clipe>()
    private var musica: Uri? = null
    private var legendas = listOf<Legenda>()

    private lateinit var lista: LinearLayout
    private lateinit var titulo: EditText
    private lateinit var status: TextView
    private val botoes = mutableListOf<Button>()

    private val pegarVideos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            val duracao = duracaoMs(uri)
            if (duracao > 0) clipes.add(Clipe(uri, 0, duracao))
        }
        mudou()
    }

    private val pegarMusica = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        musica = uri
        status.text = if (uri != null) "Música adicionada." else "Sem música."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 64, 32, 64)
        }
        botao(raiz, "Adicionar vídeos") { pegarVideos.launch(arrayOf("video/*")) }
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(lista)
        botao(raiz, "Escolher música") { pegarMusica.launch(arrayOf("audio/*")) }
        titulo = EditText(this).apply { hint = "Texto no topo do vídeo (opcional)" }
        raiz.addView(titulo)
        botao(raiz, "Editar sozinho (cortar silêncios)") { editarSozinho() }
        botao(raiz, "Gerar legendas automáticas") { gerarLegendas() }
        botao(raiz, "Exportar vídeo") { exportar() }
        status = TextView(this).apply { textSize = 16f }
        raiz.addView(status)
        setContentView(ScrollView(this).apply { addView(raiz) })
    }

    private fun botao(pai: LinearLayout, nome: String, acao: () -> Unit): Button {
        val b = Button(this).apply {
            text = nome
            setOnClickListener { acao() }
        }
        botoes.add(b)
        pai.addView(b)
        return b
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

    /** Qualquer mudança nos cortes invalida o tempo das legendas. */
    private fun mudou() {
        legendas = emptyList()
        desenharLista()
    }

    private fun desenharLista() {
        lista.removeAllViews()
        clipes.forEachIndexed { i, c ->
            val linha = LinearLayout(this)
            linha.addView(TextView(this).apply { text = "${i + 1}. " })
            val inicio = campo(c.inicioMs)
            val fim = campo(c.fimMs)
            linha.addView(inicio)
            linha.addView(TextView(this).apply { text = " até " })
            linha.addView(fim)
            lista.addView(linha)

            val acoes = LinearLayout(this)
            acoes.addView(Button(this).apply {
                text = "Cortar"
                setOnClickListener {
                    val a = ms(inicio)
                    val b = ms(fim)
                    if (a != null && b != null && a >= 0 && b > a && b <= duracaoMs(c.uri)) {
                        c.inicioMs = a
                        c.fimMs = b
                        status.text = "Clipe ${i + 1} cortado."
                        mudou()
                    } else status.text = "Tempos inválidos."
                }
            })
            acoes.addView(Button(this).apply {
                text = "Subir"
                setOnClickListener {
                    if (i > 0) {
                        clipes.add(i - 1, clipes.removeAt(i))
                        mudou()
                    }
                }
            })
            acoes.addView(Button(this).apply {
                text = "Remover"
                setOnClickListener {
                    clipes.removeAt(i)
                    mudou()
                }
            })
            lista.addView(acoes)
        }
    }

    private fun campo(valorMs: Long) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setText((valorMs / 1000.0).toString())
        minWidth = 200
    }

    private fun ms(campo: EditText): Long? =
        campo.text.toString().replace(',', '.').toDoubleOrNull()?.let { (it * 1000).toLong() }

    private fun ocupado(sim: Boolean) {
        botoes.forEach { it.isEnabled = !sim }
        for (i in 0 until lista.childCount) {
            val linha = lista.getChildAt(i) as LinearLayout
            for (j in 0 until linha.childCount) linha.getChildAt(j).isEnabled = !sim
        }
        titulo.isEnabled = !sim
        if (sim) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun temClipes(): Boolean {
        if (clipes.isEmpty()) status.text = "Adicione um vídeo primeiro."
        return clipes.isNotEmpty()
    }

    private fun <T> emSegundoPlano(tarefa: () -> T, pronto: (T) -> Unit) {
        ocupado(true)
        Thread {
            val r = runCatching(tarefa)
            runOnUiThread {
                ocupado(false)
                r.onSuccess(pronto).onFailure { status.text = "Erro: ${it.message}" }
            }
        }.start()
    }

    private fun editarSozinho() {
        if (!temClipes()) return
        status.text = "Analisando o áudio..."
        val copia = clipes.map { it.copy() }
        emSegundoPlano({
            copia.flatMap { c ->
                Audio.trechosComSom(this, c.uri, c.inicioMs, c.fimMs).map { Clipe(c.uri, it.first, it.second) }
            }
        }) { novos ->
            clipes.clear()
            clipes.addAll(novos)
            mudou()
            status.text = "Silêncios removidos: ${novos.size} trechos."
        }
    }

    private fun gerarLegendas() {
        if (!temClipes()) return
        status.text = "Preparando..."
        val copia = clipes.map { it.copy() }
        emSegundoPlano({
            Legendas.gerar(applicationContext, copia) { msg -> runOnUiThread { status.text = msg } }
        }) {
            legendas = it
            status.text = "${it.size} legendas criadas. Agora toque em Exportar."
        }
    }

    private fun exportar() {
        if (!temClipes()) return
        status.text = "Exportando... não feche o app."
        ocupado(true)
        try {
            Exportador.exportar(
                applicationContext, clipes.map { it.copy() }, musica,
                titulo.text.toString(), legendas
            ) { msg ->
                ocupado(false)
                status.text = msg
            }
        } catch (e: Exception) {
            ocupado(false)
            status.text = "Erro: ${e.message}"
        }
    }
}
