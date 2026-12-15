package com.example.gpsmapcamera

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.pow

/**
 * EMI Calculator for a solar loan: monthly EMI, interest and total payment, how much sooner the loan
 * closes when the subsidy is paid into it (banks keep the EMI and shorten the period), the EMI against
 * the monthly bill saving, and the EMI for other tenures.
 */
class EmiCalcActivity : AppCompatActivity() {

    data class Result(
        val cost: Double, val down: Double, val loan: Double, val rate: Double, val months: Int,
        val emi: Double, val interest: Double, val total: Double,
        /** With the subsidy paid into the loan the EMI stays the same and the loan closes sooner. */
        val subsidy: Double, val monthsAfterSubsidy: Int, val interestAfterSubsidy: Double, val saving: Double,
    )

    private lateinit var f: Forms
    private lateinit var name: EditText
    private lateinit var cost: EditText
    private lateinit var down: EditText
    private lateinit var rate: EditText
    private lateinit var years: EditText
    private lateinit var subsidy: EditText
    private lateinit var saving: EditText
    private lateinit var box: LinearLayout
    private lateinit var tenureBox: LinearLayout
    private var last: Result? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        f = Forms(this, "emi_calc").screen(getString(R.string.tool_emi))
        f.note(getString(R.string.emi_intro))
        name = f.text("customer", getString(R.string.calc_customer_hint))

        f.section(getString(R.string.emi_section_loan))
        cost = f.number("cost", getString(R.string.emi_cost), 210_000.0, decimals = false)
        down = f.number("down", getString(R.string.emi_down), 21_000.0, decimals = false)
        rate = f.number("rate", getString(R.string.emi_rate), 7.0)
        years = f.number("years", getString(R.string.emi_years), 5.0)

        f.section(getString(R.string.emi_section_solar))
        subsidy = f.number("subsidy", getString(R.string.emi_subsidy), 78_000.0, decimals = false)
        saving = f.number("saving", getString(R.string.emi_saving), 2_500.0, decimals = false)

        f.section(getString(R.string.calc_section_result))
        box = f.resultBox()
        f.section(getString(R.string.emi_section_tenures))
        tenureBox = f.resultBox()
        f.note(getString(R.string.emi_note), size = 12f)
        f.button(getString(R.string.emi_share_pdf)) { sharePdf() }

        f.onChange { refresh() }
        refresh()
    }

    /** Monthly instalment of a reducing-balance loan. */
    private fun emi(principal: Double, yearlyRate: Double, months: Int): Double {
        if (principal <= 0 || months <= 0) return 0.0
        val r = yearlyRate / 12 / 100
        if (r <= 0) return principal / months
        val g = (1 + r).pow(months)
        return principal * r * g / (g - 1)
    }

    private fun compute(): Result? {
        val c = Forms.value(cost)
        val d = Forms.value(down).coerceIn(0.0, max(c, 0.0))
        val loan = c - d
        val months = Math.round(Forms.value(years) * 12).toInt()
        val rt = Forms.value(rate)
        if (loan <= 0 || months <= 0 || rt < 0) return null
        val e = emi(loan, rt, months)
        val sub = Forms.value(subsidy).coerceIn(0.0, loan)
        val (m2, i2) = payoff(loan - sub, rt, e)
        return Result(c, d, loan, rt, months, e, e * months - loan, e * months,
            sub, m2, i2, Forms.value(saving))
    }

    /** Months to repay [principal] with the same [instalment] (the last one may be smaller), and the interest paid. */
    private fun payoff(principal: Double, yearlyRate: Double, instalment: Double): Pair<Int, Double> {
        if (principal <= 0 || instalment <= 0) return 0 to 0.0
        val r = yearlyRate / 12 / 100
        var balance = principal
        var interest = 0.0
        var n = 0
        while (balance > 0.005 && n < 600) {
            val i = balance * r
            if (instalment <= i) return 600 to interest
            interest += i
            balance = balance + i - instalment
            n++
        }
        return n to interest
    }

    private fun period(months: Int): String {
        val y = months / 12
        val m = months % 12
        return when {
            y == 0 -> getString(R.string.emi_n_months, m)
            m == 0 -> getString(R.string.emi_n_years, y.toString())
            else -> getString(R.string.emi_n_years, y.toString()) + " " + getString(R.string.emi_n_months, m)
        }
    }

    private fun tenure(months: Int): String =
        if (months % 12 == 0) getString(R.string.emi_n_years, (months / 12).toString())
        else getString(R.string.emi_n_months, months)

    private fun refresh() {
        box.removeAllViews()
        tenureBox.removeAllViews()
        val r = compute()
        last = r
        if (r == null) {
            f.line(box, getString(R.string.calc_fill), "")
            return
        }
        val gold = "#FFD54F"
        val green = "#69F0AE"
        val red = "#FF8A80"
        f.line(box, getString(R.string.emi_r_loan), Forms.rupees(r.loan))
        f.line(box, getString(R.string.emi_r_emi), Forms.rupees(r.emi), gold, big = true)
        f.line(box, getString(R.string.emi_r_tenure), tenure(r.months))
        f.line(box, getString(R.string.emi_r_interest), Forms.rupees(r.interest))
        f.line(box, getString(R.string.emi_r_total), Forms.rupees(r.total))
        if (r.subsidy > 0) {
            f.line(box, getString(R.string.emi_r_closes), period(r.monthsAfterSubsidy), green, big = true)
            f.line(box, getString(R.string.emi_r_sooner), period(r.months - r.monthsAfterSubsidy), green)
            f.line(box, getString(R.string.emi_r_interest_saved), Forms.rupees(r.interest - r.interestAfterSubsidy), green)
        }
        if (r.saving > 0) {
            val diff = r.saving - r.emi
            f.line(box, getString(R.string.emi_r_saving), Forms.rupees(r.saving), green)
            if (diff >= 0) f.line(box, getString(R.string.emi_r_left), Forms.rupees(diff), green, big = true)
            else f.line(box, getString(R.string.emi_r_extra), Forms.rupees(-diff), red, big = true)
        }
        for (y in listOf(3, 5, 7, 10)) {
            val m = y * 12
            val e = emi(r.loan, r.rate, m)
            f.line(tenureBox, tenure(m), Forms.rupees(e) + " · " + getString(R.string.emi_interest_short, Forms.rupees(e * m - r.loan)),
                if (m == r.months) gold else "#FFFFFF")
        }
    }

    /** One-page loan sheet (always in English) to share with the customer. */
    private fun sharePdf() {
        val r = last ?: return
        try {
            val pdf = SimplePdf()
            val navy = Color.rgb(8, 41, 95)
            val grey = Color.rgb(110, 110, 110)
            val line = Color.rgb(210, 216, 224)
            val fr = SimplePdf.Font.REGULAR
            val fb = SimplePdf.Font.BOLD
            val m = 50f
            pdf.newPage()
            var y = 70f
            pdf.text(m, y, "Solar Loan EMI Estimate", fb, 22f, navy); y += 22f
            val who = name.text.toString().trim()
            val date = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())
            pdf.text(m, y, (if (who.isNotEmpty()) "For: $who   ·   " else "") + "Date: $date", fr, 11f, grey); y += 30f

            fun row(label: String, value: String, bold: Boolean = false) {
                pdf.text(m, y, label, if (bold) fb else fr, 12f)
                pdf.text(545f - pdf.width(value, if (bold) fb else fr, 12f), y, value, if (bold) fb else fr, 12f,
                    if (bold) navy else Color.BLACK)
                y += 6f; pdf.line(m, y, 545f, y, line); y += 16f
            }
            fun head(t: String) { y += 6f; pdf.text(m, y, t, fb, 13f, navy); y += 18f }
            fun yrs(months: Int): String {
                val yy = months / 12
                val mm = months % 12
                return when {
                    yy == 0 -> "$mm months"
                    mm == 0 -> "$yy years"
                    else -> "$yy years $mm months"
                }
            }

            head("Loan")
            row("System cost", rs(r.cost))
            row("Down payment", rs(r.down))
            row("Loan amount", rs(r.loan), bold = true)
            row("Interest rate", "${Forms.fmt(r.rate)}% per year")
            row("Tenure", yrs(r.months))
            head("Repayment")
            row("Monthly EMI", rs(r.emi), bold = true)
            row("Total interest", rs(r.interest))
            row("Total payment", rs(r.total))
            if (r.subsidy > 0) {
                row("Subsidy paid into the loan", rs(r.subsidy))
                row("EMI stays", rs(r.emi))
                row("Loan closes in", yrs(r.monthsAfterSubsidy) + " (" + yrs(r.months - r.monthsAfterSubsidy) + " sooner)", bold = true)
                row("Interest saved", rs(r.interest - r.interestAfterSubsidy))
            }
            if (r.saving > 0) {
                val e = r.emi
                row("Electricity bill saving per month", rs(r.saving))
                if (r.saving >= e) row("Left with you every month after EMI", rs(r.saving - e), bold = true)
                else row("Extra to pay every month over the saving", rs(e - r.saving), bold = true)
            }
            head("EMI for other tenures")
            for (yr in listOf(3, 5, 7, 10)) {
                val e = emi(r.loan, r.rate, yr * 12)
                row("$yr years", "${rs(e)} per month · interest ${rs(e * yr * 12 - r.loan)}")
            }
            y += 8f
            pdf.text(m, y, "Estimate only, on a reducing-balance loan. The bank decides the final rate, tenure, charges and EMI.", fr, 9.5f, grey); y += 13f
            pdf.text(m, y, "With the subsidy paid into the loan account, the EMI stays the same and the loan period becomes shorter.", fr, 9.5f, grey); y += 34f

            pdf.text(m, y, "AVIP Solar · AVIP Business Solutions LLP", fb, 13f, navy); y += 17f
            pdf.text(m, y, "Call / WhatsApp: ${getString(R.string.company_phone)} · ${getString(R.string.company_phone2)}", fr, 11f); y += 15f
            pdf.text(m, y, "One stop solution for all your solar requirements", fr, 11f, grey)
            pdf.text(m, 842f - 24f, "Made with SolarSite Pro", fr, 9f, grey)

            val dir = File(cacheDir, "exports").apply { mkdirs() }
            val safe = who.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Customer" }
            val file = File(dir, "Solar loan EMI - $safe.pdf")
            pdf.writeTo(file)
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Solar loan EMI estimate")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, getString(R.string.share)))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.serial_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /** Rupee text for the PDF's standard font (₹ is not in it). */
    private fun rs(v: Double) = Forms.rupees(v).replace("₹", "Rs ")
}
