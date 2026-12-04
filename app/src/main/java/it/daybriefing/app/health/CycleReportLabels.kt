package it.daybriefing.app.health

import it.daybriefing.app.R
import it.daybriefing.app.data.health.CycleReport
import it.daybriefing.app.data.health.CycleReportLabels
import java.time.LocalDate

/** Testi del resoconto del ciclo nella lingua dell'app. */
internal fun cycleReportLabels(r: android.content.res.Resources, from: LocalDate, to: LocalDate, s: CycleReport.Summary): CycleReportLabels {
    val fmt = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)
    fun days(n: Int?) = n?.let { r.getQuantityString(R.plurals.cycle_report_days, it, it) } ?: "—"
    return CycleReportLabels(
        title = r.getString(R.string.cycle_report_title),
        period = r.getString(R.string.cycle_report_period, from.format(fmt), to.format(fmt)),
        summary = r.getString(R.string.cycle_report_summary, s.cycles, days(s.avgCycle), days(s.avgPeriod), days(s.shortest), days(s.longest)),
        footer = r.getString(R.string.report_footer),
        cyclesTitle = r.getString(R.string.cycle_report_cycles),
        cycleColumns = listOf(R.string.cycle_report_col_start, R.string.cycle_report_col_end, R.string.cycle_report_col_period, R.string.cycle_report_col_cycle).map(r::getString),
        diaryTitle = r.getString(R.string.cycle_report_diary),
        flow = r.getString(R.string.cycle_flow),
        flowLevels = listOf(R.string.cycle_flow_1, R.string.cycle_flow_2, R.string.cycle_flow_3, R.string.cycle_flow_4).map(r::getString),
        symptoms = r.getString(R.string.cycle_symptoms),
        moods = r.getString(R.string.cycle_moods),
        temperature = r.getString(R.string.cycle_temperature).substringBefore(" ("),
        masturbation = r.getString(R.string.cycle_masturbation),
        note = r.getString(R.string.cycle_note),
        withCondom = r.getString(R.string.cycle_report_condom_yes),
        withoutCondom = r.getString(R.string.cycle_report_condom_no),
        orgasmYes = r.getString(R.string.cycle_report_orgasm_yes),
        orgasmNo = r.getString(R.string.cycle_report_orgasm_no),
        yes = r.getString(R.string.cycle_yes),
        no = r.getString(R.string.cycle_no),
        sexTimes = { r.getString(R.string.cycle_report_sex, it) },
        symptomName = { r.getString(symptomLabel(it)) },
        moodName = { r.getString(cycleMoodLabel(it)) },
        periodMark = {
            r.getString(
                when (it) {
                    CycleReport.PeriodMark.START -> R.string.cycle_report_mark_start
                    CycleReport.PeriodMark.DURING -> R.string.cycle_report_mark_during
                    CycleReport.PeriodMark.END -> R.string.cycle_report_mark_end
                    CycleReport.PeriodMark.SINGLE -> R.string.cycle_report_mark_single
                },
            )
        },
        csvColumns = { intimacy ->
            val base = listOf(R.string.cycle_report_col_date, R.string.cycle_legend_logged, R.string.cycle_flow, R.string.cycle_symptoms, R.string.cycle_moods, R.string.cycle_temperature)
            val sex = if (intimacy) listOf(R.string.cycle_sex, R.string.cycle_sex_protected, R.string.cycle_sex_orgasm, R.string.cycle_masturbation) else emptyList()
            (base + sex + R.string.cycle_note).map(r::getString)
        },
    )
}
