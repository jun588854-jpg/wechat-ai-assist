package com.aiassist.wechat

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.view.WindowManager
import android.widget.EditText
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.aiassist.wechat.ai.ReplyContract
import com.aiassist.wechat.ai.ReplyPreferences

object ReplyOptionsDialog {
    fun show(context: Context, overlay: Boolean = false, consent: Boolean = false,
             onCancel: () -> Unit = {}, onConfirm: () -> Unit): AlertDialog {
        val dp = context.resources.displayMetrics.density
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
        }
        val input = EditText(context).apply {
            id = android.R.id.edit
            hint = "例如：礼貌拒绝、别太主动（可不填）"
            setText(ReplyPreferences.getRequirement(context))
            filters = arrayOf(InputFilter.LengthFilter(ReplyContract.MAX_REQUIREMENT))
            minLines = 2; maxLines = 4
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            contentDescription = "补充回复需求"
        }
        content.addView(input)
        val feelingExpression = CheckBox(context).apply {
            text = "感受表达"
            isChecked = ReplyPreferences.isFeelingExpressionEnabled(context)
            contentDescription = "启用感受表达"
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        content.addView(feelingExpression)
        if (consent) content.addView(TextView(context).apply {
            text = "所选截图将上传至火山方舟 AI 服务，请先遮挡敏感信息。通知不会自动上传。"
            setPadding(0, (12 * dp).toInt(), 0, 0)
        })
        val dialog = AlertDialog.Builder(context).setTitle("这次想怎么回复")
            .setView(content).setPositiveButton(if (consent) "同意并分析" else "开始分析") { _, _ ->
                ReplyPreferences.setRequirement(context, input.text.toString())
                ReplyPreferences.setFeelingExpressionEnabled(context, feelingExpression.isChecked)
                onConfirm()
            }.setNegativeButton("取消") { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }.create()
        if (overlay) dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        return dialog
    }
}
