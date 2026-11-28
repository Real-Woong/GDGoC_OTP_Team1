package com.gdgoc.otp.payslip.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 귀속월 수정 요청. OCR이 귀속월을 잘못 읽었거나 업로드 때 잘못 입력했을 때 고친다.
 *
 * <pre>
 * PATCH /api/payslips/{id}/pay-period
 * { "payPeriod": "2026-10" }
 * </pre>
 */
public record ChangePayPeriodRequest(
        @NotBlank(message = "귀속월은 필수입니다.")
        @Pattern(regexp = "^\\d{4}-(0[1-9]|1[0-2])$", message = "귀속월은 YYYY-MM 형식이어야 합니다.")
        String payPeriod
) {
}
