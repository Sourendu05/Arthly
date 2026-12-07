package com.sourendu.arthly.model.database

import androidx.room.TypeConverter
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.CategoryBehaviour

/**
 * Room reads enum columns by name and throws on a name it doesn't know. These two columns were
 * stored as free text and never parsed before, and early builds offered a "CREDIT_CARD" account, so
 * one old row could stop the app from opening. Unknown names fall back instead.
 *
 * The other enum columns were already read with `valueOf`, so they keep Room's strict default:
 * silently reinterpreting a ledger row's type or status would corrupt money.
 */
class LenientEnumConverters {

    @TypeConverter
    fun accountType(name: String): AccountType =
        AccountType.entries.firstOrNull { it.name == name } ?: AccountType.BANK_ACCOUNT

    @TypeConverter
    fun accountTypeName(type: AccountType): String = type.name

    @TypeConverter
    fun categoryBehaviour(name: String): CategoryBehaviour =
        CategoryBehaviour.entries.firstOrNull { it.name == name } ?: CategoryBehaviour.SPEND

    @TypeConverter
    fun categoryBehaviourName(behaviour: CategoryBehaviour): String = behaviour.name
}
