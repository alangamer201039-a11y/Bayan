package com.example

import com.example.data.remote.UrlPolicy
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UrlPolicyTest {

    @Test
    fun internalAndUnsafeAddressesAreRejected() {
        listOf(
            "file:///etc/hosts", "javascript:alert(1)", "https://localhost/a", "https://127.0.0.1/a",
            "https://192.168.1.1/a", "https://10.0.0.5/a", "https://100.64.0.1/a", "https://[::1]/a",
            "https://user:pass@ina.iq/a"
        ).forEach { assertNull(it, UrlPolicy.parse(it)) }
    }

    @Test
    fun ordinaryNewsLinksAreAccepted() {
        assertNotNull(UrlPolicy.parse("https://www.ina.iq/rss.xml"))
    }
}
