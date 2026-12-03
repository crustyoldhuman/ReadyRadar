package com.crustyoldhuman.readyradar.radar

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class NexradS3ClientTest {
    @Test
    fun buildHourPrefixHandlesMidnightAndYearRollover() {
        val jan1 = ZonedDateTime.of(2026, 1, 1, 0, 15, 0, 0, ZoneOffset.UTC)
        assertEquals("MPX_N0B_2026_01_01_00_", NexradS3Client.buildHourPrefix("mpx", "N0B", jan1))
        assertEquals("MPX_N0B_2025_12_31_23_", NexradS3Client.buildHourPrefix("MPX", "N0B", jan1.minusHours(1)))
    }

    @Test
    fun parseS3ListKeysXmlExtractsAllKeys() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
              <Name>unidata-nexrad-level3</Name>
              <Prefix>MPX_N0B_2026_11_27_21_</Prefix>
              <Contents><Key>MPX_N0B_2026_11_27_21_04_11</Key></Contents>
              <Contents><Key>MPX_N0B_2026_11_27_21_10_42</Key></Contents>
            </ListBucketResult>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val keys = NexradS3Client.parseS3ListKeysXml(xml)
        assertEquals(
            listOf("MPX_N0B_2026_11_27_21_04_11", "MPX_N0B_2026_11_27_21_10_42"),
            keys
        )
    }
}