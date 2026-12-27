package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchReportTest {
    /** The same bytes as in WatchReportTests.swift. */
    @Test
    fun `sends what the iPhone reads`() {
        val report = WatchReport(listOf(WatchReport.Line(WatchReport.Grade.GOOD, "Été", "a"), WatchReport.Line(WatchReport.Grade.MISSING, "B", "")))
        assertEquals("02010005c38974c3a90001610300014200" + "00", report.encode().joinToString("") { "%02x".format(it) })
        assertEquals(report, WatchReport.decode(report.encode()))
    }
}
