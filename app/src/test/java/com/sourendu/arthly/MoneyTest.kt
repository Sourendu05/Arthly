package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.Money
import org.junit.Test

class MoneyTest {

    private fun rupees(value: Long) = value * 100

    @Test
    fun groupsTheIndianWay() {
        assertThat(Money.format(rupees(1))).isEqualTo("₹1")
        assertThat(Money.format(rupees(999))).isEqualTo("₹999")
        assertThat(Money.format(rupees(1_000))).isEqualTo("₹1,000")
        assertThat(Money.format(rupees(54_000))).isEqualTo("₹54,000")
        assertThat(Money.format(rupees(100_000))).isEqualTo("₹1,00,000")
        assertThat(Money.format(1_234_567_890L)).isEqualTo("₹1,23,45,678.90")
        assertThat(Money.format(rupees(1_000_000_000))).isEqualTo("₹1,00,00,00,000")
    }

    @Test
    fun showsPaiseOnlyWhenThereAreAny() {
        assertThat(Money.format(0L)).isEqualTo("₹0")
        assertThat(Money.format(5L)).isEqualTo("₹0.05")
        assertThat(Money.format(50L)).isEqualTo("₹0.50")
        assertThat(Money.format(125_050L)).isEqualTo("₹1,250.50")
    }

    @Test
    fun signsNegativesAlways_andPositivesOnRequest() {
        assertThat(Money.format(-rupees(1_500))).isEqualTo("-₹1,500")
        assertThat(Money.format(-5L)).isEqualTo("-₹0.05")
        assertThat(Money.format(rupees(10), showSign = true)).isEqualTo("+₹10")
        assertThat(Money.format(0L, showSign = true)).isEqualTo("₹0")
    }

    @Test
    fun survivesTheExtremes() {
        assertThat(Money.format(Long.MIN_VALUE)).startsWith("-₹")
        assertThat(Money.format(Long.MAX_VALUE)).endsWith(".07")
    }
}
