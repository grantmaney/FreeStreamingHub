package com.grant.freestreaminghub.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** "Where to watch" shows one line per service, with clean names. */
class WatchChoicesTest {
    private fun p(id: Int, name: String, priority: Int = id) = WatchProvider(id, name, null, priority)

    @Test
    fun oneLinePerService() {
        val groups = listOf(
            WatchGroup(WatchOption.FreeWithAds, listOf(p(1, "Amazon Prime Video with Ads"), p(2, "Tubi TV"))),
            WatchGroup(WatchOption.Subscription, listOf(p(3, "Amazon Prime Video"), p(4, "Netflix"), p(5, "Netflix Standard with Ads"), p(6, "Paramount+ Amazon Channel"), p(7, "Paramount Plus"))),
            WatchGroup(WatchOption.RentOrBuy, listOf(p(8, "Amazon Video"), p(9, "Apple TV Store"))),
        )
        val choices = rankChoices(groups, mine = listOf(MyService(4, "Netflix", null)))
        // Netflix is yours, so it's first; Prime Video appears once (its free-with-ads way beats
        // rent and the subscription), Paramount+ once, Apple TV once.
        assertEquals(listOf("Netflix", "Prime Video", "Tubi", "Apple TV", "Paramount+"), choices.map { it.provider.serviceName })
        assertEquals(choices.size, choices.map { serviceKey(it.provider) }.toSet().size)
    }

    @Test
    fun namesDropAdTiersAndShowChannelHost() {
        assertEquals("Prime Video", p(1, "Amazon Prime Video with Ads").serviceName)
        assertEquals("Netflix", p(1, "Netflix Basic with Ads").serviceName)
        assertEquals("STARZ via Prime Video", p(1, "Starz Amazon Channel").serviceName)
        assertEquals(serviceKey(p(1, "Peacock Premium")), serviceKey(p(2, "Peacock Premium Plus")))
    }
}
