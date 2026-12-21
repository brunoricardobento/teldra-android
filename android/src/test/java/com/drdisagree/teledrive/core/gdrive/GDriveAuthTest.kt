package com.drdisagree.teledrive.core.gdrive

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GDriveAuthTest {

    private fun refusal(code: Int, body: String) = GDriveAuth.refusal(GDriveException(code, body))

    @Test
    fun `a changed or deleted client is a key refusal`() {
        assertEquals(
            GDriveAuth.REFUSED_KEY,
            refusal(401, "{\n  \"error\": \"invalid_client\",\n  \"error_description\": \"The provided client secret is invalid.\"\n}")
        )
    }

    @Test
    fun `a revoked or expired session is a session refusal`() {
        assertEquals(GDriveAuth.REFUSED_SESSION, refusal(400, "{\"error\":\"invalid_grant\"}"))
    }

    @Test
    fun `network and server errors are not refusals`() {
        assertNull(GDriveAuth.refusal(IOException("timeout")))
        assertNull(refusal(503, "{\"error\":\"invalid_client\"}"))
        assertNull(refusal(400, "{\"error\":\"invalid_request\"}"))
        assertNull(refusal(400, ""))
    }

    @Test
    fun `an account is usable only when accepted and not paused`() {
        val ok = GDriveAuth.Account("id", "secret", refreshToken = "r")
        assertTrue(ok.usable)
        assertFalse(ok.copy(refused = GDriveAuth.REFUSED_KEY).usable)
        assertFalse(ok.copy(paused = true).usable)
        assertFalse(GDriveAuth.Account("id", "secret").usable)
    }

    @Test
    fun `the JSON of a desktop client gives the ID and the secret`() {
        assertEquals("id" to "secret", GDriveAuth.credentialFromJson("""{"installed":{"client_id":" id ","client_secret":"secret","project_id":"p"}}"""))
        assertEquals("id" to "secret", GDriveAuth.credentialFromJson("\uFEFF{\"client_id\":\"id\",\"client_secret\":\"secret\"}"))
    }

    @Test
    fun `other files are rejected`() {
        assertNull(GDriveAuth.credentialFromJson("""{"web":{"client_id":"id","client_secret":"secret"}}"""))
        assertNull(GDriveAuth.credentialFromJson("""{"installed":{"client_id":"id"}}"""))
        assertNull(GDriveAuth.credentialFromJson("""{"type":"service_account","client_id":"1"}"""))
        assertNull(GDriveAuth.credentialFromJson("not json"))
        assertNull(GDriveAuth.credentialFromJson(""))
    }
}
