package com.aiassist.wechat.ai

data class AnalysisRecord(
    val id: String,
    val profileId: String,
    val timestamp: Long,
    val emotion: String = "",
    val analysis: String = "",
    val warning: String = "",
    val timing: String = "",
    val replies: List<String> = emptyList(),
    val draftEvaluation: String = "",
    val draftOptimized: String = ""
)
