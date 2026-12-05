package com.sourendu.arthly.model.domain

/** A change that would break a budget rule. The message is shown to the user. */
class BudgetRuleException(message: String) : IllegalArgumentException(message)

object AllocationValidator {

    const val MAX_NAME_LENGTH = 30
    const val MAX_SUBCATEGORIES_PER_CATEGORY = 25

    /** General holds what the other subcategories don't claim, and may never go below zero. */
    fun generalRemainder(
        category: CategoryKey,
        categoryPaise: Long,
        otherSubcategoriesPaise: Long
    ): Long {
        val remainder = BudgetEngine.calculateGeneralAllocation(categoryPaise, otherSubcategoriesPaise)
        if (remainder < 0) {
            throw BudgetRuleException(
                "${category.displayName} subcategories exceed its budget by ${Money.format(-remainder)}."
            )
        }
        return remainder
    }

    /** Returns the trimmed name. [siblingNames] are the other active names in the same category. */
    fun validSubcategoryName(name: String, siblingNames: List<String>): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw BudgetRuleException("Name cannot be blank.")
        if (trimmed.length > MAX_NAME_LENGTH) {
            throw BudgetRuleException("Name can be at most $MAX_NAME_LENGTH characters.")
        }
        if (siblingNames.any { it.equals(trimmed, ignoreCase = true) }) {
            throw BudgetRuleException("\"$trimmed\" already exists in this category.")
        }
        return trimmed
    }

    fun requireRoomForSubcategory(currentCount: Int) {
        if (currentCount >= MAX_SUBCATEGORIES_PER_CATEGORY) {
            throw BudgetRuleException("A category can hold at most $MAX_SUBCATEGORIES_PER_CATEGORY subcategories.")
        }
    }
}
