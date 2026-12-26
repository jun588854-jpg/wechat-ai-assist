package com.aiassist.wechat.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakerSideTest {
    @Test fun rightBubbleIsUserEvenIfModelSaidOpponent() =
        assertEquals("用户", ConversationSnapshot.speakerFromSide("右", "对方"))

    @Test fun leftBubbleIsOpponent() =
        assertEquals("对方", ConversationSnapshot.speakerFromSide("左", "用户"))

    @Test fun missingOrUnsureSideKeepsStatedSpeaker() {
        assertEquals("用户", ConversationSnapshot.speakerFromSide("", "用户"))
        assertEquals("不确定", ConversationSnapshot.speakerFromSide("不确定", "不确定"))
    }
}
