package com.codemastersk.workledger.data.entity

object BillingType {
    const val HOURLY = "HOURLY"
    const val PER_QUESTION = "PER_QUESTION"
    const val PER_PAGE = "PER_PAGE"
    const val PER_IMAGE = "PER_IMAGE"
    const val PER_VIDEO = "PER_VIDEO"
    const val PER_DESIGN = "PER_DESIGN"
    const val PER_LEVEL = "PER_LEVEL"
    const val PER_TOPIC = "PER_TOPIC"
    const val PER_SET = "PER_SET"
    const val PER_DOCUMENT = "PER_DOCUMENT"
    const val PER_ITEM = "PER_ITEM"
    const val MONTHLY_PACKAGE = "MONTHLY_PACKAGE"
    const val FIXED_AMOUNT = "FIXED_AMOUNT"
    const val CUSTOM_UNIT = "CUSTOM_UNIT"

    val ALL = listOf(
        HOURLY,
        PER_QUESTION,
        PER_PAGE,
        PER_IMAGE,
        PER_VIDEO,
        PER_DESIGN,
        PER_LEVEL,
        PER_TOPIC,
        PER_SET,
        PER_DOCUMENT,
        PER_ITEM,
        MONTHLY_PACKAGE,
        FIXED_AMOUNT,
        CUSTOM_UNIT
    )

    fun displayLabel(type: String): String = when (type) {
        HOURLY -> "Per Hour"
        PER_QUESTION -> "Per Question"
        PER_PAGE -> "Per Page"
        PER_IMAGE -> "Per Image"
        PER_VIDEO -> "Per Video"
        PER_DESIGN -> "Per Design"
        PER_LEVEL -> "Per Level"
        PER_TOPIC -> "Per Topic"
        PER_SET -> "Per Set"
        PER_DOCUMENT -> "Per Document"
        PER_ITEM -> "Per Item"
        MONTHLY_PACKAGE -> "Monthly"
        FIXED_AMOUNT -> "Fixed"
        CUSTOM_UNIT -> "Custom"
        else -> type
    }

    fun defaultUnitFor(type: String): String = when (type) {
        HOURLY -> "hr"
        PER_QUESTION -> "question"
        PER_PAGE -> "page"
        PER_IMAGE -> "image"
        PER_VIDEO -> "video"
        PER_DESIGN -> "design"
        PER_LEVEL -> "level"
        PER_TOPIC -> "topic"
        PER_SET -> "set"
        PER_DOCUMENT -> "doc"
        PER_ITEM -> "item"
        MONTHLY_PACKAGE -> "month"
        FIXED_AMOUNT -> "project"
        CUSTOM_UNIT -> "unit"
        else -> "unit"
    }

    fun isFixedLike(type: String): Boolean =
        type == FIXED_AMOUNT || type == MONTHLY_PACKAGE
}

object BillingTemplate {
    const val STANDARD = "STANDARD"
    const val TOPIC_BASED = "TOPIC_BASED"
    const val LEVEL_BASED = "LEVEL_BASED"
    const val MULTI_COMPONENT = "MULTI_COMPONENT"
    const val MONTHLY_PACKAGE = "MONTHLY_PACKAGE"
    const val EXPENSE = "EXPENSE"

    val SERVICE_TEMPLATES = listOf(
        STANDARD,
        TOPIC_BASED,
        LEVEL_BASED,
        MULTI_COMPONENT,
        MONTHLY_PACKAGE
    )

    fun displayLabel(template: String): String = when (template) {
        STANDARD -> "Standard"
        TOPIC_BASED -> "Topic Based"
        LEVEL_BASED -> "Level Based"
        MULTI_COMPONENT -> "Pages + Images"
        MONTHLY_PACKAGE -> "Monthly Package"
        EXPENSE -> "Purchase & Expense"
        else -> template
    }
}

object DropdownGroup {
    const val CLIENT_CATEGORY = "CLIENT_CATEGORY"
    const val SERVICE_NAME = "SERVICE_NAME"
    const val SERVICE_CATEGORY = "SERVICE_CATEGORY"
    const val SUBJECT = "SUBJECT"
    const val TOPIC = "TOPIC"
    const val LEVEL = "LEVEL"
    const val INSTITUTE = "INSTITUTE"
    const val CLASS_NAME = "CLASS_NAME"
    const val EXPENSE_CATEGORY = "EXPENSE_CATEGORY"
    const val PACKAGE_DELIVERABLE = "PACKAGE_DELIVERABLE"
}

object PortalType {
    const val TEACHER = "TEACHER"
    const val STUDENT = "STUDENT"
}

object DocumentType {
    const val MONTHLY_INVOICE = "MONTHLY_INVOICE"
    const val DETAILED_WORK_REPORT = "DETAILED_WORK_REPORT"
    const val COMBINED_INVOICE_REPORT = "COMBINED_INVOICE_REPORT"
    const val PAYMENT_STATEMENT = "PAYMENT_STATEMENT"
    const val PAYMENT_RECEIPT = "PAYMENT_RECEIPT"
    const val DATE_RANGE_STATEMENT = "DATE_RANGE_STATEMENT"

    fun displayLabel(type: String): String = when (type) {
        MONTHLY_INVOICE -> "Original Invoice"
        DETAILED_WORK_REPORT -> "Detailed Work Report"
        COMBINED_INVOICE_REPORT -> "Invoice + Work Breakdown"
        PAYMENT_STATEMENT -> "Updated Payment Statement"
        PAYMENT_RECEIPT -> "Payment Receipt"
        DATE_RANGE_STATEMENT -> "Date-Range Statement"
        else -> type
    }
}

object BillStatus {
    const val NOT_CREATED = "NOT_CREATED"
    const val DRAFT = "DRAFT"
    const val UNPAID = "UNPAID"
    const val PARTIALLY_PAID = "PARTIALLY_PAID"
    const val PAID = "PAID"
    const val CANCELLED = "CANCELLED"

    fun displayLabel(status: String): String = when (status) {
        NOT_CREATED -> "Not Created"
        DRAFT -> "Draft"
        UNPAID -> "Unpaid"
        PARTIALLY_PAID -> "Partially Paid"
        PAID -> "Paid"
        CANCELLED -> "Cancelled"
        else -> status
    }
}

object ItemSection {
    const val SERVICE = "SERVICE"
    const val PROJECT = "PROJECT"
}

object PaymentMethod {
    const val CASH = "CASH"
    const val UPI = "UPI"
    const val BANK_TRANSFER = "BANK_TRANSFER"
    const val OTHER = "OTHER"

    val ALL = listOf(UPI, BANK_TRANSFER, CASH, OTHER)

    fun displayLabel(method: String): String = when (method) {
        CASH -> "Cash"
        UPI -> "UPI"
        BANK_TRANSFER -> "Bank Transfer"
        OTHER -> "Other"
        else -> method
    }
}

object InvoiceTemplate {
    const val DETAILED = "DETAILED"
    const val COMPACT = "COMPACT"
}

object ThemeMode {
    const val DARK = "DARK"
    const val LIGHT = "LIGHT"
    const val SYSTEM = "SYSTEM"
}
