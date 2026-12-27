package com.exemplo.editorvideo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** Linha do tempo: um bloco por clipe, proporcional à duração. Toque para posicionar. */
class Timeline(context: Context) : View(context) {
    var projeto = Projeto()
        set(v) {
            field = v
            invalidate()
        }
    var posicaoMs = 0L
        set(v) {
            field = v
            invalidate()
        }
    var selecionado = 0
        set(v) {
            field = v
            invalidate()
        }
    var aoTocar: (Long) -> Unit = {}

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val densidade = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val total = projeto.duracaoMs.coerceAtLeast(1)
        var x = 0f
        projeto.clipes.forEachIndexed { i, c ->
            val w = width * c.duracaoMs / total.toFloat()
            tinta.color = if (i == selecionado) 0xFF8B5CF6.toInt() else 0xFF2E2E3A.toInt()
            canvas.drawRoundRect(
                x + densidade, 0f, x + w - densidade, height.toFloat(), 6 * densidade, 6 * densidade, tinta
            )
            if (w > 24 * densidade) {
                tinta.color = -1
                tinta.textSize = 12 * densidade
                canvas.drawText("${i + 1}", x + 8 * densidade, height / 2f + 4 * densidade, tinta)
            }
            x += w
        }
        tinta.color = 0xFFFFD60A.toInt()
        val cursor = width * posicaoMs / total.toFloat()
        canvas.drawRect(cursor - densidade, 0f, cursor + densidade, height.toFloat(), tinta)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (projeto.clipes.isEmpty() || !isEnabled) return false
        parent.requestDisallowInterceptTouchEvent(true)
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            aoTocar((projeto.duracaoMs * (e.x / width).coerceIn(0f, 1f)).toLong())
        }
        return true
    }
}
