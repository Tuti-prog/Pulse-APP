package com.example

import com.example.data.google.GoogleApiHttpException
import com.example.data.google.defaultApiLibraryUrl
import com.example.data.google.extractActivationUrl
import com.example.data.google.parseGoogleErrorBody
import com.example.data.google.parseIsoTimestampMillis
import com.example.data.integrations.ExchangeRateSnapshot
import com.example.data.pc.GoogleSheetsRepository
import com.example.model.CurrencyCode
import com.example.model.Expense
import com.example.model.computeExpenseTotalsInArs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkspaceSyncParsingTest {

    @Test
    fun parseIsoTimestampMillis_handlesRfc3339VariantsAndDateOnly() {
        val utcPlain = parseIsoTimestampMillis("2026-12-15T18:00:00Z")
        val utcMillis = parseIsoTimestampMillis("2026-12-15T18:00:00.000Z")
        val offsetMillis = parseIsoTimestampMillis("2026-12-15T15:00:00.000-03:00")
        val dateOnly = parseIsoTimestampMillis("2026-12-15")

        assertTrue(utcPlain > 0L)
        assertEquals(utcPlain, utcMillis)
        assertEquals(utcPlain, offsetMillis)
        assertTrue(dateOnly > 0L)
        assertEquals(0L, parseIsoTimestampMillis(""))
    }

    @Test
    fun parseGoogleErrorBody_extractsStatusAndMessage() {
        val raw = """
            {
              "error": {
                "code": 403,
                "message": "Request had insufficient authentication scopes.",
                "status": "PERMISSION_DENIED"
              }
            }
        """.trimIndent()
        val (status, msg) = parseGoogleErrorBody(raw)
        assertEquals("PERMISSION_DENIED", status)
        assertEquals("Request had insufficient authentication scopes.", msg)
    }

    @Test
    fun parseSheetAmount_handlesArgentineAndUsFormats() {
        assertEquals(1500.50, GoogleSheetsRepository.parseSheetAmount("$ 1.500,50")!!, 0.001)
        assertEquals(1500.50, GoogleSheetsRepository.parseSheetAmount("1,500.50")!!, 0.001)
        assertEquals(25.5, GoogleSheetsRepository.parseSheetAmount("25,50")!!, 0.001)
        assertEquals(25.5, GoogleSheetsRepository.parseSheetAmount("25.5")!!, 0.001)
        assertEquals(1200.0, GoogleSheetsRepository.parseSheetAmount("1200")!!, 0.001)
        assertEquals("1200", GoogleSheetsRepository.formatSheetAmount(1200.0))
    }

    @Test
    fun google403DisabledApi_extractsActivationUrlAndDetectsDisabledState() {
        val disabledMsg =
            "Google Calendar API has not been used in project 495086430801 before or it is disabled. Enable it by visiting https://console.developers.google.com/apis/api/calendar-json.googleapis.com/overview?project=495086430801 then retry."
        val extracted = extractActivationUrl("Google Calendar", null, disabledMsg)
        assertEquals(
            "https://console.developers.google.com/apis/api/calendar-json.googleapis.com/overview?project=495086430801",
            extracted,
        )
        assertEquals(
            "https://console.cloud.google.com/apis/library/sheets.googleapis.com?project=gen-lang-client-0146076987",
            defaultApiLibraryUrl("Google Sheets"),
        )

        val disabledException = GoogleApiHttpException(
            httpCode = 403,
            apiStatus = "PERMISSION_DENIED",
            rawDetail = disabledMsg,
            activationUrl = extracted,
            userMessage = "Falta habilitar la API.",
        )
        assertTrue(disabledException.isApiDisabled())
        assertFalse(disabledException.isInsufficientScope())
    }

    @Test
    fun computeExpenseTotalsInArs_convertsUsdAndCombinesIntoPesos() {
        val rates = ExchangeRateSnapshot(
            oficialSell = 1050.0,
            mepSell = 1200.0,
            blueSell = 1250.0,
            updatedLabel = "Hoy",
        )
        val expenses = listOf(
            Expense(id = "1", title = "Café", amount = 5000.0, currency = CurrencyCode.ARS.code),
            Expense(id = "2", title = "Suscripción", amount = 10.0, currency = CurrencyCode.USD.code),
        )

        val mepTotals = computeExpenseTotalsInArs(expenses, rates.rateFor("MEP"))
        assertEquals(5000.0, mepTotals.arsNativeTotal, 0.001)
        assertEquals(10.0, mepTotals.usdNativeTotal, 0.001)
        assertEquals(12000.0, mepTotals.usdEquivalentInArs!!, 0.001)
        assertEquals(17000.0, mepTotals.combinedTotalInArs, 0.001)
        assertFalse(mepTotals.hasUnconvertedUsd)

        val blueTotals = computeExpenseTotalsInArs(expenses, rates.rateFor("BLUE"))
        assertEquals(17500.0, blueTotals.combinedTotalInArs, 0.001)
    }
}
