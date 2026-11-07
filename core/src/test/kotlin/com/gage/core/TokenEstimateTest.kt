/*
 * GAGE — TokenEstimate/UsageAnchor 单元测试。
 * SPDX-License-Identifier: Apache-2.0
 */
package com.gage.core

import com.gage.core.agent.TokenEstimate
import com.gage.core.agent.UsageAnchor
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenEstimateTest {

    @Test
    fun `cjk counts heavier than ascii`() {
        // 等字符数对比：8 个 CJK ≈ 6 令牌，8 个 ASCII ≈ 2 令牌
        val zh = TokenEstimate.text("打开设置并截图啊嗯")
        val en = TokenEstimate.text("abcdefgh")
        assertTrue("CJK 更贵：$zh vs $en", zh > en)
        // 校准是平滑的，不是跳变
        assertTrue(zh > 0 && en > 0)
    }

    @Test
    fun `image scales with pixels`() {
        org.junit.Assert.assertEquals(200, TokenEstimate.image(100, 100))
        assertTrue(TokenEstimate.image(1080, 2400) > 2000)
    }

    @Test
    fun `anchor calibrates toward real usage`() {
        val anchor = UsageAnchor()
        // 真实用量是估算的 2 倍 → 系数上移
        anchor.observe(realInputTokens = 2000, estimatedTokens = 1000)
        val up = anchor.estimate(1000)
        // 真实用量是估算的一半 → 系数下移
        anchor.observe(realInputTokens = 250, estimatedTokens = 1000)
        val down = anchor.estimate(1000)
        assertTrue("上移: $up", up > 1000)
        assertTrue("下移: $down", down < up)
    }
}
