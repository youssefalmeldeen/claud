package com.cardsense.data.db

import com.cardsense.core.model.Bank
import com.cardsense.core.model.Category

/**
 * Reference data shipped with the app. Bank sender IDs are deliberately empty:
 * they are filled in from real SMS in Phase 2, never guessed.
 */
object SeedData {

    val banks = listOf(
        Bank("banque_misr", "Banque Misr", "بنك مصر", emptyList(), true),
        Bank("nbe", "National Bank of Egypt", "البنك الأهلي المصري", emptyList(), true),
        Bank("cib", "CIB", "البنك التجاري الدولي", emptyList(), true),
        Bank("qnb", "QNB", "بنك QNB", emptyList(), true),
        Bank("banque_du_caire", "Banque du Caire", "بنك القاهرة", emptyList(), true),
        Bank("alexbank", "AlexBank", "بنك الإسكندرية", emptyList(), true),
        /** Cards/accounts found in SMS from a bank the app has no template for yet. */
        Bank(OTHER_BANK_ID, "Other bank", "بنك آخر", emptyList(), true),
    )

    const val OTHER_BANK_ID = "other"

    /** Category ids double as icon keys in the UI. */
    val categories = listOf(
        Category("groceries", "Groceries", "بقالة وسوبر ماركت", 0xFF2BD99FL, true),
        Category("restaurants", "Restaurants & Cafes", "مطاعم وكافيهات", 0xFFFF8A4CL, true),
        Category("shopping", "Shopping", "تسوق", 0xFFB57BFFL, true),
        Category("transportation", "Transportation", "مواصلات", 0xFF4CC3FFL, true),
        Category("fuel", "Fuel", "وقود", 0xFFFFC542L, true),
        Category("utilities", "Utilities", "فواتير ومرافق", 0xFF7A8CA8L, true),
        Category("healthcare", "Healthcare", "رعاية صحية", 0xFFFF5A6EL, true),
        Category("entertainment", "Entertainment", "ترفيه", 0xFFFF6FD8L, true),
        Category("online_shopping", "Online Shopping", "تسوق أونلاين", 0xFF2F7BFFL, true),
        Category("travel", "Travel", "سفر", 0xFF22D3EEL, true),
        Category("atm", "ATM Withdrawals", "سحب نقدي", 0xFF9BA7BBL, true),
        Category("transfers", "Transfers", "تحويلات", 0xFF8FA8FFL, true),
        Category("instapay", "InstaPay", "إنستاباي", 0xFF7C5CFFL, true),
        Category("income", "Income", "دخل", 0xFF2BD99FL, true),
        Category("other", "Other", "أخرى", 0xFF5C6B84L, true),
    )
}
