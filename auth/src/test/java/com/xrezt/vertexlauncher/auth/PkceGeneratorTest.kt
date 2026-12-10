package com.xrezt.vertexlauncher.auth

import com.xrezt.vertexlauncher.auth.network.MicrosoftOAuthClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PkceGeneratorTest {

    @Test
    fun pkceChallengeMatchesRfc7636Vector() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, MicrosoftOAuthClient.createPkceChallenge(verifier))
    }

    @Test
    fun randomGeneratorProducesUniqueValues() {
        val a = MicrosoftOAuthClient.generateRandomUrlSafe(32)
        val b = MicrosoftOAuthClient.generateRandomUrlSafe(32)
        assertNotEquals(a, b)
    }
}
