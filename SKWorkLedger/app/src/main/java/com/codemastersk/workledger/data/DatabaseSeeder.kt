package com.codemastersk.workledger.data

import com.codemastersk.workledger.data.entity.*
import com.codemastersk.workledger.data.model.LinkedPricingComponent
import com.codemastersk.workledger.data.model.PackageDeliverableTarget
import com.google.gson.Gson
import java.util.Calendar

object DatabaseSeeder {

    private val gson = Gson()

    suspend fun seedIfEmpty(db: WorkLedgerDatabase) {
        val settingsDao = db.settingsDao()
        if (settingsDao.getSettings() == null) {
            settingsDao.saveSettings(AppSettingsEntity())
        }

        val serviceDao = db.serviceDao()
        if (serviceDao.getAllCategories().isEmpty()) {
            serviceDao.insertCategories(
                listOf(
                    ServiceCategoryEntity(name = "Website & Tech", sortOrder = 1),
                    ServiceCategoryEntity(name = "Development", sortOrder = 2),
                    ServiceCategoryEntity(name = "Academic & Content", sortOrder = 3),
                    ServiceCategoryEntity(name = "Portal Installation", sortOrder = 4),
                    ServiceCategoryEntity(name = "Video & Animation", sortOrder = 5),
                    ServiceCategoryEntity(name = "Design & Social Media", sortOrder = 6),
                    ServiceCategoryEntity(name = "General", sortOrder = 7)
                )
            )
        }

        // Always ensure missing master dropdown options exist (non-destructive, INSERT IGNORE)
        ensureMasterDropdownDefaults(db)

        val clientDao = db.clientDao()
        if (clientDao.count() > 0) {
            // Existing user database: safely add ONLY newly requested missing services/packages
            // without ever overwriting user rates or restoring deleted unrelated services!
            ensureRequestedDefaultServices(db)
            return
        }

        // Fresh install: seed exact Section 04 initial client configurations
        val englishJibiLinked = gson.toJson(
            listOf(
                LinkedPricingComponent("TEACHER_PORTAL", "Teacher Portal Installation", "PER_LEVEL", 2000L, enabled = true, optional = true),
                LinkedPricingComponent("STUDENT_PORTAL", "Student Portal Installation", "PER_TOPIC", 5000L, enabled = true, optional = true),
                LinkedPricingComponent("PDF_PREP", "PDF Preparation", "PER_PAGE", 200L, enabled = true, optional = true)
            )
        )

        // Client 1: EnglishJibi Classes
        val englishJibiId = clientDao.insert(
            ClientEntity(
                name = "EnglishJibi Classes",
                businessCategory = "Education & Technology",
                initials = "EJ",
                notes = "Question typing, portal installations, PDF/Word prep, working hours and module development."
            )
        )
        serviceDao.insertServices(
            listOf(
                ClientServiceEntity(clientId = englishJibiId, name = "Working Hours", categoryName = "Website & Tech", billingType = BillingType.HOURLY, defaultUnit = "hr", defaultRatePaise = 6000L, sortOrder = 1, templateType = BillingTemplate.STANDARD),
                ClientServiceEntity(clientId = englishJibiId, name = "New Module Development", categoryName = "Development", billingType = BillingType.FIXED_AMOUNT, defaultUnit = "project", defaultRatePaise = 0L, sortOrder = 2, templateType = BillingTemplate.STANDARD),
                ClientServiceEntity(clientId = englishJibiId, name = "Question Typing", categoryName = "Academic & Content", billingType = BillingType.PER_QUESTION, defaultUnit = "question", defaultRatePaise = 150L, sortOrder = 3, templateType = BillingTemplate.LEVEL_BASED, defaultEntryFormat = "", linkedComponentsJson = englishJibiLinked),
                ClientServiceEntity(clientId = englishJibiId, name = "PDF Preparation", categoryName = "Academic & Content", billingType = BillingType.PER_PAGE, defaultUnit = "page", defaultRatePaise = 200L, sortOrder = 4, templateType = BillingTemplate.STANDARD),
                ClientServiceEntity(clientId = englishJibiId, name = "Word File Typing", categoryName = "Academic & Content", billingType = BillingType.PER_PAGE, defaultUnit = "page", defaultRatePaise = 1300L, sortOrder = 5, templateType = BillingTemplate.STANDARD),
                ClientServiceEntity(clientId = englishJibiId, name = "Teacher Portal Installation", categoryName = "Portal Installation", billingType = BillingType.PER_LEVEL, defaultUnit = "level", defaultRatePaise = 2000L, sortOrder = 6, templateType = BillingTemplate.STANDARD),
                ClientServiceEntity(clientId = englishJibiId, name = "Student Portal Installation", categoryName = "Portal Installation", billingType = BillingType.PER_TOPIC, defaultUnit = "topic", defaultRatePaise = 5000L, sortOrder = 7, templateType = BillingTemplate.STANDARD)
            )
        )

        // Client 2: BioPoint
        val bioPointLinked = gson.toJson(
            listOf(
                LinkedPricingComponent("ADDITIONAL_IMAGES", "Additional Images", "PER_IMAGE", 500L, enabled = true, optional = true)
            )
        )
        val bioPointId = clientDao.insert(
            ClientEntity(
                name = "BioPoint",
                businessCategory = "Education & Website Services",
                initials = "BP",
                notes = "Question paper typing (pages + images), monthly website maintenance, and question updates."
            )
        )
        serviceDao.insertServices(
            listOf(
                ClientServiceEntity(clientId = bioPointId, name = "Question Typing", categoryName = "Academic & Content", billingType = BillingType.PER_PAGE, defaultUnit = "page", defaultRatePaise = 2000L, sortOrder = 1, templateType = BillingTemplate.MULTI_COMPONENT, linkedComponentsJson = bioPointLinked),
                ClientServiceEntity(clientId = bioPointId, name = "Website Maintenance", categoryName = "Website & Tech", billingType = BillingType.MONTHLY_PACKAGE, defaultUnit = "month", defaultRatePaise = 250000L, sortOrder = 2, templateType = BillingTemplate.STANDARD, isRecurring = true),
                ClientServiceEntity(clientId = bioPointId, name = "Question Updates", categoryName = "Academic & Content", billingType = BillingType.PER_QUESTION, defaultUnit = "question", defaultRatePaise = 150L, sortOrder = 3, templateType = BillingTemplate.STANDARD)
            )
        )

        // Client 3: RN Design & Construction
        val rnId = clientDao.insert(
            ClientEntity(
                name = "RN Design & Construction",
                businessCategory = "Creative & Social Media Services",
                initials = "RN",
                notes = "Video editing, AI videos, short animation, posters, and optional monthly creative package."
            )
        )
        serviceDao.insertServices(
            listOf(
                ClientServiceEntity(clientId = rnId, name = "Video Editing", categoryName = "Video & Animation", billingType = BillingType.PER_VIDEO, defaultUnit = "video", defaultRatePaise = 45000L, sortOrder = 1),
                ClientServiceEntity(clientId = rnId, name = "AI Video Creation", categoryName = "Video & Animation", billingType = BillingType.PER_VIDEO, defaultUnit = "video", defaultRatePaise = 30000L, sortOrder = 2),
                ClientServiceEntity(clientId = rnId, name = "Short Animation", categoryName = "Video & Animation", billingType = BillingType.FIXED_AMOUNT, defaultUnit = "animation", defaultRatePaise = 15000L, sortOrder = 3),
                ClientServiceEntity(clientId = rnId, name = "Poster Designing", categoryName = "Design & Social Media", billingType = BillingType.PER_DESIGN, defaultUnit = "design", defaultRatePaise = 10000L, sortOrder = 4),
                ClientServiceEntity(clientId = rnId, name = "Social Media Handling", categoryName = "Design & Social Media", billingType = BillingType.CUSTOM_UNIT, defaultUnit = "unit", defaultRatePaise = 0L, sortOrder = 5),
                ClientServiceEntity(clientId = rnId, name = "Additional Creative Work", categoryName = "General", billingType = BillingType.CUSTOM_UNIT, defaultUnit = "unit", defaultRatePaise = 0L, sortOrder = 6)
            )
        )

        // Optional RNDC Monthly Creative Package template (price left user-defined = 0L!)
        val cal = Calendar.getInstance()
        val rnDeliverables = gson.toJson(
            listOf(
                PackageDeliverableTarget("Posters", 4),
                PackageDeliverableTarget("Animated Videos", 4),
                PackageDeliverableTarget("AI Videos", 2),
                PackageDeliverableTarget("Normal Videos", 2)
            )
        )
        db.structuredConfigDao().insertPackage(
            MonthlyPackageEntity(
                clientId = rnId,
                name = "Monthly Creative Package",
                monthlyPricePaise = 0L, // User-defined; never assumed!
                effectiveYear = cal.get(Calendar.YEAR),
                effectiveMonth = cal.get(Calendar.MONTH) + 1,
                deliverablesJson = rnDeliverables,
                notes = "Set agreed monthly package price in Client → Services.",
                isActive = true
            )
        )
    }

    private suspend fun ensureMasterDropdownDefaults(db: WorkLedgerDatabase) {
        val dao = db.structuredConfigDao()
        val defaults = listOf(
            // Client categories
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLIENT_CATEGORY, label = "Education & Technology", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLIENT_CATEGORY, label = "Education & Website Services", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLIENT_CATEGORY, label = "Creative & Social Media Services", sortOrder = 3),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLIENT_CATEGORY, label = "Software & Consulting", sortOrder = 4),
            // Academic levels
            MasterDropdownOptionEntity(groupKey = DropdownGroup.LEVEL, label = "Primary", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.LEVEL, label = "Middle", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.LEVEL, label = "High", sortOrder = 3),
            // BioPoint Institutes
            MasterDropdownOptionEntity(groupKey = DropdownGroup.INSTITUTE, label = "BioPoint", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.INSTITUTE, label = "VABA Classes", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.INSTITUTE, label = "Talent Explore Academy", sortOrder = 3),
            // Classes
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLASS_NAME, label = "Class 8", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLASS_NAME, label = "Class 9", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLASS_NAME, label = "Class 10", sortOrder = 3),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLASS_NAME, label = "Class 11", sortOrder = 4),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.CLASS_NAME, label = "Class 12", sortOrder = 5),
            // Expense categories
            MasterDropdownOptionEntity(groupKey = DropdownGroup.EXPENSE_CATEGORY, label = "Purchase", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.EXPENSE_CATEGORY, label = "Hardware & Accessories", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.EXPENSE_CATEGORY, label = "Domain & Hosting", sortOrder = 3),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.EXPENSE_CATEGORY, label = "Software Subscription", sortOrder = 4),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.EXPENSE_CATEGORY, label = "Printing & Stationery", sortOrder = 5),
            // Package deliverables
            MasterDropdownOptionEntity(groupKey = DropdownGroup.PACKAGE_DELIVERABLE, label = "Posters", sortOrder = 1),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.PACKAGE_DELIVERABLE, label = "Animated Videos", sortOrder = 2),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.PACKAGE_DELIVERABLE, label = "AI Videos", sortOrder = 3),
            MasterDropdownOptionEntity(groupKey = DropdownGroup.PACKAGE_DELIVERABLE, label = "Normal Videos", sortOrder = 4)
        )
        dao.insertOptions(defaults)
    }

    /**
     * Safe, idempotent upgrade helper for existing user databases:
     * - Adds Teacher Portal Installation (₹20/level) & Student Portal Installation (₹50/topic) to EnglishJibi if missing.
     * - Links Additional Images (₹5/image) to BioPoint Question Typing if not yet configured.
     * - Adds optional RNDC Monthly Creative Package (4/4/2/2, price user-defined) if none exists.
     * NEVER overwrites existing custom rates or restores deleted unrelated services.
     */
    private suspend fun ensureRequestedDefaultServices(db: WorkLedgerDatabase) {
        val clients = db.clientDao().getAllClients()
        val serviceDao = db.serviceDao()
        val structDao = db.structuredConfigDao()

        val ej = clients.find { it.name.contains("EnglishJibi", ignoreCase = true) }
        if (ej != null) {
            val svcs = serviceDao.getServicesForClient(ej.id)
            if (svcs.none { it.name.contains("Teacher Portal", ignoreCase = true) }) {
                serviceDao.insertService(
                    ClientServiceEntity(
                        clientId = ej.id, name = "Teacher Portal Installation",
                        categoryName = "Portal Installation", billingType = BillingType.PER_LEVEL,
                        defaultUnit = "level", defaultRatePaise = 2000L, sortOrder = svcs.size + 1
                    )
                )
            }
            if (svcs.none { it.name.contains("Student Portal", ignoreCase = true) }) {
                serviceDao.insertService(
                    ClientServiceEntity(
                        clientId = ej.id, name = "Student Portal Installation",
                        categoryName = "Portal Installation", billingType = BillingType.PER_TOPIC,
                        defaultUnit = "topic", defaultRatePaise = 5000L, sortOrder = svcs.size + 2
                    )
                )
            }
            svcs.find { it.name.equals("Question Typing", ignoreCase = true) && it.linkedComponentsJson.isBlank() }?.let { qt ->
                val linked = gson.toJson(
                    listOf(
                        LinkedPricingComponent("TEACHER_PORTAL", "Teacher Portal Installation", "PER_LEVEL", 2000L, true, true),
                        LinkedPricingComponent("STUDENT_PORTAL", "Student Portal Installation", "PER_TOPIC", 5000L, true, true),
                        LinkedPricingComponent("PDF_PREP", "PDF Preparation", "PER_PAGE", 200L, true, true)
                    )
                )
                serviceDao.updateService(qt.copy(templateType = BillingTemplate.LEVEL_BASED, linkedComponentsJson = linked))
            }
        }

        val bp = clients.find { it.name.contains("BioPoint", ignoreCase = true) }
        if (bp != null) {
            val svcs = serviceDao.getServicesForClient(bp.id)
            svcs.find { it.name.equals("Question Typing", ignoreCase = true) && it.linkedComponentsJson.isBlank() }?.let { qt ->
                val linked = gson.toJson(listOf(LinkedPricingComponent("ADDITIONAL_IMAGES", "Additional Images", "PER_IMAGE", 500L, true, true)))
                serviceDao.updateService(qt.copy(templateType = BillingTemplate.MULTI_COMPONENT, linkedComponentsJson = linked))
            }
            svcs.find { it.name.contains("Website Maintenance", ignoreCase = true) && !it.isRecurring }?.let { wm ->
                serviceDao.updateService(wm.copy(isRecurring = true))
            }
        }

        val rn = clients.find { it.name.contains("RN Design", ignoreCase = true) || it.name.contains("RNDC", ignoreCase = true) }
        if (rn != null && structDao.getPackagesForClient(rn.id).isEmpty()) {
            val cal = Calendar.getInstance()
            val delivs = gson.toJson(
                listOf(
                    PackageDeliverableTarget("Posters", 4),
                    PackageDeliverableTarget("Animated Videos", 4),
                    PackageDeliverableTarget("AI Videos", 2),
                    PackageDeliverableTarget("Normal Videos", 2)
                )
            )
            structDao.insertPackage(
                MonthlyPackageEntity(
                    clientId = rn.id, name = "Monthly Creative Package",
                    monthlyPricePaise = 0L,
                    effectiveYear = cal.get(Calendar.YEAR),
                    effectiveMonth = cal.get(Calendar.MONTH) + 1,
                    deliverablesJson = delivs,
                    notes = "Set agreed monthly package price.",
                    isActive = true
                )
            )
        }
    }
}
