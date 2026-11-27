package cn.aibandu.discussion

import android.content.Context
import android.annotation.SuppressLint
import android.view.Gravity
import android.widget.LinearLayout
import cn.aibandu.ui.UiKit

/** The empty discussion's greeting and reading-context choice. */
@SuppressLint("ViewConstructor")
class ChatWelcomeView(context: Context, scopeType: String,
    onScope: (String, () -> Unit) -> Unit) : LinearLayout(context) {
    init {
        val ui = UiKit(context)
        tag = "chat-welcome"
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, 0, 0, ui.chatDp(48))
        addView(ui.text("让每一次阅读，都有回声。", 24f * ui.chatScale, UiKit.CHAT_INK).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
        }, LayoutParams(-1, -2))

        addView(ChatScopeSelector(context, scopeType, onScope),
            LayoutParams(ui.chatDp(248), -2).apply { topMargin = ui.chatDp(28) })
    }
}
