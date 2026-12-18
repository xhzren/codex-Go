package io.github.xhzren.codexgo.probe

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

/** Lightweight harness for the first device build. No WebView or embedded account form. */
internal class ProbeView(private val app: Activity) {
    private val ink = Color.rgb(26,32,56)
    private val grey = Color.rgb(84,98,126)
    private val purple = Color.rgb(89,67,209)
    private val tint = Color.rgb(236,232,255)
    private val white = Color.WHITE
    private fun dip(n: Int) = (n * app.resources.displayMetrics.density).toInt()
    private fun shape(bg: Int, radius: Int) = GradientDrawable().apply {
        setColor(bg); cornerRadius = dip(radius).toFloat()
    }
    private fun col() = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(app).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun LinearLayout.add(view: View, weight: Float = 0f, gap: Int = 0, height: Int = -2) {
        val vertical = orientation == LinearLayout.VERTICAL
        val width = if (vertical) -1 else if (weight > 0f) 0 else -2
        addView(view, LinearLayout.LayoutParams(width, height, weight).apply {
            if (vertical) topMargin = dip(gap) else leftMargin = dip(gap)
        })
    }
    private fun label(title: String, size: Int = 14, color: Int = ink, bold: Boolean = false) =
        TextView(app).apply {
            text = title; textSize = size.toFloat(); setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
    private fun button(title: String, solid: Boolean = false) = Button(app).apply {
        text = title; textSize = 14f; isAllCaps = false
        background = shape(if (solid) purple else tint, 14)
        setTextColor(if (solid) white else purple)
        setPadding(dip(10),dip(8),dip(10),dip(8))
        minWidth = 0; minimumWidth = 0; stateListAnimator = null
    }
    val action = button("启动容器", true)
    val tools = button("检查终端")
    val info = button("诊断")
    val submit = button("发送",true)
    val reset = button("新会话")
    val message = EditText(app).apply {
        hint = "登录后可发送测试消息"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        maxLines = 4; textSize = 15f; setTextColor(ink); setHintTextColor(grey)
        background = null; setPadding(dip(10),dip(10),dip(4),dip(10))
    }
    private val status = label("准备就绪",16,white,true)
    private val detail = label("只在本机运行，首次启动需要解压镜像。",12,Color.rgb(208,213,243))
    private val messages = col()
    private val scroll = ScrollView(app).apply { addView(messages); isFillViewport = true }
    private var reply: TextView? = null

    init {
        val root = col().apply { setPadding(dip(16),dip(10),dip(16),dip(12)) }
        val header = row()
        header.add(label("Codex Go",24,ink,true),1f)
        header.add(label("ARM64   /   α3",12,grey,true))
        header.add(info,gap=12)
        root.add(header)
        val card = col().apply {
            background = shape(ink,20); setPadding(dip(17),dip(16),dip(17),dip(16))
        }
        card.add(label("UBUNTU 24.04   •   CODEX 0.178.0",11,Color.rgb(165,220,209),true))
        card.add(status,gap=9)
        card.add(detail,gap=4)
        root.add(card,gap=11)
        val controls = row()
        controls.add(action,1.35f);controls.add(tools,1f,8);controls.add(reset,1f,8)
        root.add(controls,gap=11)
        root.add(scroll,weight=1f,gap=9,height=0)
        val input = row().apply { background=shape(white,18);setPadding(dip(4),dip(5),dip(6),dip(5)) }
        input.add(message,1f);input.add(submit,gap=3)
        root.add(input,gap=9)
        app.setContentView(root)
    }
    fun state(title:String, description:String){
        status.text=title;detail.text=description
    }
    fun stateButton(b:Button,title:String,enabled:Boolean){
        b.text=title;b.isEnabled=enabled;b.alpha=if(enabled) 1f else .45f
    }
    fun clear(){messages.removeAllViews();reply=null}
    fun note(s:String,user:Boolean=false):TextView {
        val t=label(s,15,if(user) purple else ink).apply {
            setLineSpacing(dip(2).toFloat(),1f)
            setTextIsSelectable(true)
            background=shape(if(user) tint else white,15)
            setPadding(dip(14),dip(12),dip(14),dip(12))
        }
        messages.add(t,gap=8);bottom();return t
    }
    fun delta(s:String){
        val t=reply ?: note("").also { reply=it }
        t.append(s);bottom()
    }
    fun complete(s:String?=null){
        if(!s.isNullOrBlank())(reply ?: note("")).text=s
        reply=null
    }
    private fun bottom(){scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }}
}
