package com.grant.freestreaminghub

import com.grant.freestreaminghub.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    @Test
    fun updateFileSitsNextToTheStreamList() {
        assertEquals(
            "https://gist.githubusercontent.com/someone/abc123/raw/sportslive_update.json",
            Updates.infoUrl("https://gist.githubusercontent.com/someone/abc123/raw/list.txt"),
        )
        assertEquals(
            "https://gist.githubusercontent.com/someone/abc123/raw/sportslive_update.json",
            Updates.infoUrl("https://gist.githubusercontent.com/someone/abc123/raw/0f9e/list.txt?x=1"),
        )
        assertNull(Updates.infoUrl("https://example.com/list.m3u"))
    }
}
