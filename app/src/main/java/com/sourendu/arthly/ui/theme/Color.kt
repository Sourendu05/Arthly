package com.sourendu.arthly.ui.theme

import androidx.compose.ui.graphics.Color
import com.sourendu.arthly.model.domain.CategoryKey

// Arthly Emerald Palette
val EmeraldPrimary = Color(0xFF0F766E)
val EmeraldOnPrimary = Color(0xFFFFFFFF)
val EmeraldPrimaryContainer = Color(0xFFCCFBF1)
val EmeraldOnPrimaryContainer = Color(0xFF115E59)

val MintAccent = Color(0xFF10B981)
val SlateBackgroundLight = Color(0xFFF8FAFC)
val SlateSurfaceLight = Color(0xFFFFFFFF)
val SlateBorderLight = Color(0xFFE2E8F0)
val TextPrimaryLight = Color(0xFF0F172A)
val TextSecondaryLight = Color(0xFF64748B)

// Dark Theme Colors
val EmeraldPrimaryDark = Color(0xFF2DD4BF)
val EmeraldOnPrimaryDark = Color(0xFF042F2E)
val EmeraldPrimaryContainerDark = Color(0xFF134E4A)
val EmeraldOnPrimaryContainerDark = Color(0xFF99F6E4)

val SlateBackgroundDark = Color(0xFF090D16)
val SlateSurfaceDark = Color(0xFF131B2E)
val SlateBorderDark = Color(0xFF1E293B)
val TextPrimaryDark = Color(0xFFF1F5F9)
val TextSecondaryDark = Color(0xFF94A3B8)

// Status & Warnings
val SoftWarning = Color(0xFFF59E0B)
val SoftOverspend = Color(0xFFEF4444)
val SoftSuccess = Color(0xFF10B981)

// Category Semantic Colors
val EssentialsColor = Color(0xFF0D9488)      // Teal
val LifestyleColor = Color(0xFF6366F1)       // Indigo
val CommitmentsColor = Color(0xFFF59E0B)     // Amber
val SafetyNetColor = Color(0xFF10B981)       // Emerald
val WealthBuildingColor = Color(0xFF3B82F6)  // Royal Blue

fun getCategoryColor(key: CategoryKey): Color = when (key) {
    CategoryKey.ESSENTIALS -> EssentialsColor
    CategoryKey.LIFESTYLE -> LifestyleColor
    CategoryKey.COMMITMENTS -> CommitmentsColor
    CategoryKey.SAFETY_NET -> SafetyNetColor
    CategoryKey.WEALTH_BUILDING -> WealthBuildingColor
}
