package com.example.givixi.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuditChainTest {
    private val signer = SoftwareSigner()
    private val key = Ecdsa.publicFromDer(signer.publicKeyDer)

    private fun chain(n: Int, by: TicketSigner = signer): List<AuditEntry> {
        val out = ArrayList<AuditEntry>()
        repeat(n) { out += AuditChain.append(out.lastOrNull(), 1000L + it, "Bán vé", "vé $it, 3000đ", by) }
        return out
    }
    private fun brokenAt(l: List<AuditEntry>) = AuditChain.check(l, key).brokenAt

    @Test
    fun intactChainPasses() { assertNull(brokenAt(chain(6))); assertNull(brokenAt(emptyList())) }

    @Test
    fun editDeleteInsertAndReorderAreDetected() {
        val l = chain(6)
        assertEquals(3L, brokenAt(l.mapIndexed { i, e -> if (i == 2) e.copy(detail = "vé 2, 0đ") else e }))
        assertEquals(4L, brokenAt(l.mapIndexed { i, e -> if (i == 3) e.copy(at = 1) else e }))
        assertEquals(3L, brokenAt(l.filterIndexed { i, _ -> i != 2 }))
        assertEquals(2L, brokenAt(listOf(l[0], l[2], l[1]) + l.drop(3)))
        assertEquals(1L, brokenAt(l.drop(1)))
        assertEquals(3L, brokenAt(l.take(2) + l[1] + l.drop(2)))
    }

    @Test
    fun recomputedChainWithoutTheKeyIsDetected() = assertEquals(1L, brokenAt(chain(6, SoftwareSigner())))

    @Test
    fun truncatedTailNeedsThePrintedCode() {
        val l = chain(6)
        assertNull(brokenAt(l.take(4)))
        assertEquals(false, l.take(4).any { it.code == l[5].code })
    }
}
