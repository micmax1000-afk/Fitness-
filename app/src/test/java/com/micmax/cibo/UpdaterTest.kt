package com.micmax.cibo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private fun release(tag: String, prerelease: Boolean = false, draft: Boolean = false, apk: Boolean = true) =
        """{"tag_name":"$tag","name":"Cibo e ricette $tag","body":"Novità","prerelease":$prerelease,"draft":$draft,""" +
            """"assets":[${if (apk) """{"name":"cibo-e-ricette.apk","browser_download_url":"https://example.invalid/cibo-e-ricette.apk","size":123456}""" else ""}]}"""

    @Test fun codeFromTag() {
        assertEquals(1031, UpdateLogic.codeFromTag("v1.7.0-b1031"))
        assertEquals(1030, UpdateLogic.codeFromTag(" v1.6.0-b1030 "))
        assertNull(UpdateLogic.codeFromTag("v1.7.0"))
        assertNull(UpdateLogic.codeFromTag("v1.7.0-b1031-extra"))
        assertNull(UpdateLogic.codeFromTag(""))
    }

    @Test fun parseRelease() {
        val r = UpdateLogic.parseRelease(release("v1.7.0-b1031"))!!
        assertEquals("v1.7.0-b1031", r.tag)
        assertEquals(1031, r.code)
        assertEquals("Novità", r.notes)
        assertEquals("https://example.invalid/cibo-e-ricette.apk", r.apkUrl)
        assertEquals(123456L, r.size)
        assertNull(UpdateLogic.parseRelease(release("v1.7.0-b1031", apk = false)))
        assertNull(UpdateLogic.parseRelease("{non valido"))
        assertNull(UpdateLogic.parseRelease("""{"tag_name":"v1.7.0"}"""))
    }

    @Test fun provaAndDraftAreAlwaysExcluded() {
        assertTrue(UpdateLogic.isProva("v1.7.0-prova-b1031"))
        assertFalse(UpdateLogic.isProva("v1.7.0-b1031"))
        assertNull(UpdateLogic.parseRelease(release("v1.7.0-prova-b1031", prerelease = true)))
        // anche se per errore non fosse marcata prerelease, il tag «prova» resta escluso
        assertNull(UpdateLogic.parseRelease(release("v1.7.0-prova-b1031")))
        assertNull(UpdateLogic.parseRelease(release("v1.7.0-b1031", prerelease = true)))
        assertNull(UpdateLogic.parseRelease(release("v1.7.0-b1031", draft = true)))
    }

    @Test fun pickBestChoosesNewestStable() {
        val list = "[" + listOf(
            release("v1.6.0-b1030"),
            release("v1.8.0-prova-b1099", prerelease = true),
            release("v1.7.0-b1040"),
            release("v1.7.1-b1035")
        ).joinToString(",") + "]"
        val best = UpdateLogic.pickBest(list)!!
        assertEquals(1040, best.code)
        assertEquals("v1.7.0-b1040", best.tag)
        assertNull(UpdateLogic.pickBest("[]"))
        assertNull(UpdateLogic.pickBest("boh"))
    }

    @Test fun isNewerComparesBuildCodes() {
        val r = UpdateLogic.parseRelease(release("v1.7.0-b1031"))
        assertTrue(UpdateLogic.isNewer(r, 1030))
        assertFalse(UpdateLogic.isNewer(r, 1031))
        assertFalse(UpdateLogic.isNewer(r, 2000))
        assertFalse(UpdateLogic.isNewer(null, 1))
    }
}
