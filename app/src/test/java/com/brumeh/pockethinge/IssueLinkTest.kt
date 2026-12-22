package com.brumeh.pockethinge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

class IssueLinkTest {
    // Diagnostics.build's layout with every line, three screen commands and their longest output kept (200 characters).
    private val report = """
        Pocket Hinge diagnostics
        Hinge: 0.9.5 (release)
        Android: 13 (SDK 33), AYANEO Pocket DS
        Firmware: 01.00_20261104_private_user / AYANEO/AYANEO_PocketDS/PocketDS:13/TKQ1.230811.002/eng.root.20261104.135043:user/release-keys
        Access: xsu=true root=false shizuku=NOT_RUNNING shizukuRoot=false; helper on
        Shell used: XSU
        uid=0(root) gid=0(root) groups=0(root) context=u:r:xsud:s0
        u:r:xsud:s0
        mnt=mnt:[4026531841]
        xsu: /product/bin/xsu
        su: /debug_ramdisk/su
        30.7:MAGISK:R
        dual_display_mode: 1 (prop 1)
        Panels (top, bottom): (4630946412288502659, 4630946708815090308)
        SurfaceFlinger:
        Display 4630946412288502659 (internal, primary, "")
           powerMode=On
        Display 4630946708815090308 (internal, "")
           powerMode=On
        Display 4630946412288502659 (HWC display 0): port=131 pnpId=QCM displayName=""
        Display 4630946708815090308 (HWC display 3): port=132 pnpId=QCM displayName=""
        Logical displays (logical id, physical):
        displayId 0 uniqueId "local:4630946412288502659"
        displayId 2 uniqueId "local:4630946708815090308"
        Screen off: state NONE, now 1
        Last screen commands (newest first):
        via XSU: settings put global dual_display_mode 1; sleep 1; b=${'$'}(settings get system screen_brightness); settin
        exit 0
        ---
        via XSU: settings put global dual_display_mode 3
        exit 0
        ---
        via XSU: panel off bottom 4630946708815090308
        exit 2
        ${"java.lang.IllegalStateException: something failed while the panel went off ".repeat(3).take(200)}
    """.trimIndent()

    private fun params(url: String) = url.substringAfter('?').split('&').associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    @Test fun theDiagnosticsFitInTheLink() {
        val url = Diagnostics.issueUrl("AYANEO Pocket DS", "0.9.5", report)
        assertTrue("${url.length}", url.length <= Diagnostics.MAX_ISSUE_URL)
        val p = params(url)
        assertEquals("bug_report.yml", p["template"])
        assertEquals("Problem on AYANEO Pocket DS", p["title"])
        assertEquals("0.9.5", p["version"])
        // Every character comes back as it was: & # + and new lines do not cut the report short.
        assertEquals("```\n${report.trimEnd()}\n```", p["report"])
        assertFalse(url.contains(' ') || url.contains('\n') || url.contains('+'))
    }

    @Test fun tooLongForTheLinkLeavesTheDiagnosticsOut() {
        val url = Diagnostics.issueUrl("AYANEO Pocket DS", "0.9.5", report.repeat(3))
        assertFalse("&report=" in url)
        assertEquals("AYANEO Pocket DS", params(url)["model"])
    }

    @Test fun everyFilledFieldIsInTheForm() {
        val p = params(Diagnostics.issueUrl("AYANEO Pocket DS", "0.9.5", "short"))
        val form = File("../.github/ISSUE_TEMPLATE/${p.getValue("template")}").readText()
        val ids = Regex("""(?m)^\s+id:\s*(\S+)""").findAll(form).map { it.groupValues[1] }.toSet()
        // title and template are GitHub's own parameters; the rest must name a field of the form.
        assertEquals(setOf("model", "version", "report"), p.keys - setOf("template", "title"))
        assertTrue("$ids", ids.containsAll(p.keys - setOf("template", "title")))
    }

    @Test fun noPathInTheUsersStorageReachesTheIssue() {
        // Command output is the one part that could name a file: paths in the user's storage and content links go.
        val out = Diagnostics.scrub(
            "cp: /storage/emulated/0/ROMs/nds/Some Game (USA).nds: No such file\n" +
                "open /sdcard/Download/notes.txt failed\nread /storage/1A2B-3C4D/Guides/map.png\n" +
                "/data/user/0/com.brumeh.pockethinge/files/x /data/media/0/DCIM/a.jpg /mnt/user/0/emulated/0/b\n" +
                "content://com.android.externalstorage.documents/tree/primary%3AGuides",
        )
        for (leak in listOf("ROMs", "Some Game", "notes.txt", "Guides", "map.png", "DCIM", "a.jpg", "com.brumeh.pockethinge/files")) {
            assertFalse("$leak in $out", out.contains(leak))
        }
        // System paths stay: they say how the command ran and name nothing of the user's.
        assertEquals(report, Diagnostics.scrub(report))
        val system = "xsu: /product/bin/xsu\nCLASSPATH=/data/local/tmp/pockethinge-panel.apk app_process /system/bin"
        assertEquals(system, Diagnostics.scrub(system))
    }
}
