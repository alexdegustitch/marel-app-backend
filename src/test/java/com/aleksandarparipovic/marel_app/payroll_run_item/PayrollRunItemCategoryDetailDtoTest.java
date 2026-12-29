package com.aleksandarparipovic.marel_app.payroll_run_item;

import com.aleksandarparipovic.marel_app.payroll_run_item.dto.PayrollRunItemCategoryDetailDto;
import com.aleksandarparipovic.marel_app.payroll_run_item_category.PayrollRunItemCategory;
import com.aleksandarparipovic.marel_app.work_code.WorkCodeCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** A row priced by its category's own rate says so; the payslip shows it beside the figure. */
class PayrollRunItemCategoryDetailDtoTest {

    private static boolean rateFromCategory(Boolean fixed, String categoryRate) {
        var category = new WorkCodeCategory();
        category.setId(1L);
        category.setFixedHourlyRate(fixed);
        category.setHourlyRate(categoryRate != null ? new BigDecimal(categoryRate) : null);
        var row = new PayrollRunItemCategory();
        row.setWorkCodeCategory(category);
        row.setHourlyRate(new BigDecimal("400.00"));
        return new PayrollRunItemCategoryDetailDto(row).isRateFromCategory();
    }

    @Test
    @DisplayName("a fixed rate is the category's, even when it equals the worker's")
    void fixedRateIsTheCategorys() {
        assertThat(rateFromCategory(true, "400.00")).isTrue();
    }

    @Test
    @DisplayName("everything else is paid at the payroll's rate")
    void otherwiseThePayrolls() {
        assertThat(rateFromCategory(false, "380.00")).isFalse();
        assertThat(rateFromCategory(null, null)).isFalse();
        // Fixed without a figure: the calculation falls back to the payroll's rate.
        assertThat(rateFromCategory(true, null)).isFalse();
    }
}
