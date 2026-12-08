package com.codemastersk.workledger.data.model

import com.codemastersk.workledger.data.entity.BillingTemplate

data class LinkedPricingComponent(
    val key: String, // e.g. ADDITIONAL_IMAGES, TEACHER_PORTAL, STUDENT_PORTAL, PDF_PREP, PRINTING
    val name: String,
    val basis: String, // PER_IMAGE, PER_LEVEL, PER_TOPIC, PER_PAGE, FIXED
    val defaultRatePaise: Long,
    val enabled: Boolean = true,
    val optional: Boolean = true
)

data class LevelWorkRow(
    val levelName: String, // Primary, Middle, High
    val sets: Int = 0,
    val questions: Int = 0,
    val pdfDocs: Int = 0,
    val pdfPages: Int = 0,
    val teacherPortalInstalled: Boolean = false,
    val teacherPortalDateMillis: Long? = null,
    val notes: String = ""
)

/**
 * Immutable snapshot stored in BillItemEntity.structuredDataJson for EnglishJibi
 * Topic-Based & Level-Based Question Typing (and Portal Installation-only items).
 */
data class QuestionWorkStructuredData(
    val entryFormat: String = BillingTemplate.TOPIC_BASED, // TOPIC_BASED or LEVEL_BASED
    val subject: String = "",
    val topic: String = "",
    val workBatchId: String = "default",
    val questionRatePaise: Long = 150L,
    val teacherPortalRatePaise: Long = 2000L,
    val studentPortalRatePaise: Long = 5000L,
    val pdfPageRatePaise: Long = 200L,
    // Topic-based quantities (used when entryFormat == TOPIC_BASED)
    val sets: Int = 0,
    val questions: Int = 0,
    val pdfDocs: Int = 0,
    val pdfPages: Int = 0,
    val teacherPortalQty: Int = 0, // For topic-based or installation-only
    val teacherPortalDateMillis: Long? = null,
    // Level-based rows (used when entryFormat == LEVEL_BASED)
    val levels: List<LevelWorkRow> = emptyList(),
    // Linked charges toggles & flags
    val studentPortalInstalled: Boolean = false,
    val studentPortalDateMillis: Long? = null,
    val pdfChargeEnabled: Boolean = true,
    val printedPages: Int = 0,
    val printingRatePaise: Long = 0L,
    val printingChargeEnabled: Boolean = false,
    // Calculated component snapshots
    val questionTypingAmountPaise: Long = 0L,
    val teacherPortalAmountPaise: Long = 0L,
    val studentPortalAmountPaise: Long = 0L,
    val pdfPrepAmountPaise: Long = 0L,
    val printingAmountPaise: Long = 0L,
    // True when user explicitly saved an incomplete work entry as a draft (excluded from totals & PDFs until confirmed)
    val isDraft: Boolean = false
)

object SubjectInputMode {
    const val HIDDEN = "HIDDEN"
    const val OPTIONAL_TEXT = "OPTIONAL_TEXT"
    const val DROPDOWN = "DROPDOWN"

    val ALL = listOf(OPTIONAL_TEXT, DROPDOWN, HIDDEN)

    fun displayLabel(mode: String): String = when (mode) {
        HIDDEN -> "Hidden (not needed)"
        DROPDOWN -> "Optional dropdown list"
        else -> "Optional text field"
    }
}

object TopicInputMode {
    const val MANUAL = "MANUAL"
    const val SUGGESTIONS = "SUGGESTIONS"
    const val DROPDOWN = "DROPDOWN"

    val ALL = listOf(SUGGESTIONS, MANUAL, DROPDOWN)

    fun displayLabel(mode: String): String = when (mode) {
        MANUAL -> "Manual text entry"
        DROPDOWN -> "Strict dropdown list"
        else -> "Text with topic suggestions"
    }
}

/**
 * Per-service subject & topic configuration encoded into ClientServiceEntity.defaultEntryFormat
 * without requiring a database schema migration.
 * Legacy values ("", "LEVEL_BASED", "TOPIC_BASED") remain 100% compatible.
 */
data class ServiceWorkConfig(
    val entryFormat: String = "",
    val subjectMode: String = SubjectInputMode.OPTIONAL_TEXT,
    val topicMode: String = TopicInputMode.SUGGESTIONS
) {
    fun encode(): String {
        val parts = mutableListOf<String>()
        if (entryFormat.isNotBlank()) parts.add(entryFormat)
        parts.add("subj=$subjectMode")
        parts.add("topic=$topicMode")
        return parts.joinToString("|")
    }

    companion object {
        fun parse(raw: String?): ServiceWorkConfig {
            if (raw.isNullOrBlank()) return ServiceWorkConfig()
            val tokens = raw.split("|").map { it.trim() }.filter { it.isNotEmpty() }
            var format = ""
            var subj = SubjectInputMode.OPTIONAL_TEXT
            var topic = TopicInputMode.SUGGESTIONS
            for (t in tokens) {
                when {
                    t.startsWith("subj=") -> {
                        val v = t.removePrefix("subj=")
                        if (v in SubjectInputMode.ALL) subj = v
                    }
                    t.startsWith("topic=") -> {
                        val v = t.removePrefix("topic=")
                        if (v in TopicInputMode.ALL) topic = v
                    }
                    t == BillingTemplate.LEVEL_BASED || t == BillingTemplate.TOPIC_BASED -> format = t
                }
            }
            return ServiceWorkConfig(entryFormat = format, subjectMode = subj, topicMode = topic)
        }

        fun serviceScopeKey(serviceId: Long): String = "svc_$serviceId"
    }
}

/**
 * Immutable snapshot stored in BillItemEntity.structuredDataJson for BioPoint
 * Multi-Component Question Typing (Pages + Optional Additional Images).
 */
data class BioPointPaperStructuredData(
    val institute: String = "",
    val className: String = "",
    val subject: String = "",
    val paperTitle: String = "",
    val pages: Int = 0,
    val pageRatePaise: Long = 2000L,
    val images: Int = 0,
    val imageRatePaise: Long = 500L,
    val pageChargePaise: Long = 0L,
    val imageChargePaise: Long = 0L
)

data class PackageDeliverableTarget(
    val name: String,
    val targetQty: Int,
    val linkedServiceId: Long? = null
)

data class PackageDeliverableProgress(
    val name: String,
    val targetQty: Int,
    val completedQty: Int = 0
)

/**
 * Immutable snapshot stored in BillItemEntity.structuredDataJson for Monthly Package bills.
 */
data class MonthlyPackageStructuredData(
    val packageId: Long = 0L,
    val packageName: String = "",
    val deliverables: List<PackageDeliverableProgress> = emptyList()
)

/**
 * Per-client, per-document-type PDF visibility preferences.
 * Toggles ONLY affect display; financial totals always remain accurate.
 */
data class DocumentOptions(
    val includeWorkBreakdown: Boolean = true,
    val includePricingComponents: Boolean = true,
    val includeWorkDescriptions: Boolean = true,
    val includeSubjectAndTopic: Boolean = true,
    val includeLevelDetails: Boolean = true,
    val includeSets: Boolean = true,
    val includeQuestions: Boolean = true,
    val includePdfDocCount: Boolean = true,
    val includePdfPages: Boolean = true,
    val includeTeacherPortal: Boolean = true,
    val includeStudentPortal: Boolean = true,
    val includeInstituteAndClass: Boolean = true,
    val includeCompletionDates: Boolean = true,
    val includePackageProgress: Boolean = true,
    val includeExpenses: Boolean = true,
    val includePurchaseDates: Boolean = true,
    val includePaymentHistory: Boolean = true,
    val showPaymentDates: Boolean = true,
    val showPaymentMethods: Boolean = true,
    val showTransactionRefs: Boolean = true,
    val showPreviousOutstanding: Boolean = true,
    val includeNotes: Boolean = true,
    val includeBusinessContact: Boolean = true
)
