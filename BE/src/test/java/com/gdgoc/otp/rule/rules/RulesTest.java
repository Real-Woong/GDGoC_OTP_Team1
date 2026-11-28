package com.gdgoc.otp.rule.rules;

import com.gdgoc.otp.finding.domain.Severity;
import com.gdgoc.otp.payslip.domain.PayslipFieldKey;
import com.gdgoc.otp.rule.engine.CheckContext;
import com.gdgoc.otp.rule.engine.RuleResult;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gdgoc.otp.payslip.domain.PayslipFieldKey.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 점검 규칙 단위 테스트. 스프링·DB 없이 규칙 객체만 만들어 바로 실행한다(빠름).
 *
 * <p>주의: 아래 테스트의 비율·한도 숫자는 "규칙 로직이 숫자를 받으면 이렇게 동작한다"를 보는 임의 값이다.
 * 실제 세법 수치가 아니다.</p>
 */
class RulesTest {

    /** 테스트용 점검 재료를 쉽게 만드는 빌더. */
    static class Ctx {
        final Map<PayslipFieldKey, Integer> fields = new EnumMap<>(PayslipFieldKey.class);
        final Map<String, Object> params = new HashMap<>();
        Boolean isSme;

        Ctx field(PayslipFieldKey key, Integer value) { fields.put(key, value); return this; }
        Ctx param(String name, Object value) { params.put(name, value); return this; }
        Ctx sme(Boolean value) { isSme = value; return this; }

        CheckContext build() {
            return new CheckContext("2026-03", 2001, LocalDate.of(2026, 3, 2), isSme, fields, params,
                    LocalDate.of(2026, 4, 10));
        }
    }

    @Nested
    class 합계검증 {
        TotalConsistencyRule rule = new TotalConsistencyRule();

        @Test
        void 합계가_맞으면_결과없음() {
            CheckContext ctx = new Ctx().field(BASE_SALARY, 2_000_000).field(MEAL_ALLOWANCE, 200_000)
                    .field(PAYMENT_TOTAL, 2_200_000).build();
            assertThat(rule.evaluate(ctx)).isEmpty();
        }

        @Test
        void 항목합이_합계보다_크면_WARNING() {
            CheckContext ctx = new Ctx().field(BASE_SALARY, 2_000_000).field(MEAL_ALLOWANCE, 200_000)
                    .field(PAYMENT_TOTAL, 2_100_000).build();
            List<RuleResult> results = rule.evaluate(ctx);
            assertThat(results).singleElement().satisfies(r -> {
                assertThat(r.ruleCode()).isEqualTo(TotalConsistencyRule.PAYMENT_CODE);
                assertThat(r.severity()).isEqualTo(Severity.WARNING);
                assertThat(r.message()).contains("100,000원 많습니다");
            });
        }

        @Test
        void 항목합이_합계보다_작으면_INFO_표준외_항목_가능성() {
            CheckContext ctx = new Ctx().field(NATIONAL_PENSION, 100_000).field(DEDUCTION_TOTAL, 150_000).build();
            assertThat(rule.evaluate(ctx)).singleElement().satisfies(r -> {
                assertThat(r.ruleCode()).isEqualTo(TotalConsistencyRule.DEDUCTION_CODE);
                assertThat(r.severity()).isEqualTo(Severity.INFO);
            });
        }

        @Test
        void 합계칸이_없으면_판단하지_않는다() {
            CheckContext ctx = new Ctx().field(BASE_SALARY, 2_000_000).build();
            assertThat(rule.evaluate(ctx)).isEmpty();
        }
    }

    @Nested
    class 실수령액검증 {
        NetPayRule rule = new NetPayRule();

        @Test
        void 지급_빼기_공제가_실수령액이면_결과없음() {
            CheckContext ctx = new Ctx().field(PAYMENT_TOTAL, 2_500_000).field(DEDUCTION_TOTAL, 300_000)
                    .field(NET_PAY, 2_200_000).build();
            assertThat(rule.evaluate(ctx)).isEmpty();
        }

        @Test
        void 다르면_WARNING() {
            CheckContext ctx = new Ctx().field(PAYMENT_TOTAL, 2_500_000).field(DEDUCTION_TOTAL, 300_000)
                    .field(NET_PAY, 2_100_000).build();
            assertThat(rule.evaluate(ctx)).singleElement()
                    .satisfies(r -> assertThat(r.severity()).isEqualTo(Severity.WARNING));
        }

        @Test
        void 값_하나라도_없으면_판단하지_않는다() {
            CheckContext ctx = new Ctx().field(PAYMENT_TOTAL, 2_500_000).field(NET_PAY, 2_100_000).build();
            assertThat(rule.evaluate(ctx)).isEmpty();
        }
    }

    @Nested
    class 지방소득세 {
        LocalIncomeTaxRule rule = new LocalIncomeTaxRule();

        @Test
        void 비율_수치가_없으면_아무것도_하지_않는다() {
            CheckContext ctx = new Ctx().field(INCOME_TAX, 50_000).field(LOCAL_INCOME_TAX, 1).build();
            assertThat(rule.evaluate(ctx)).isEmpty();
        }

        @Test
        void 비율이_있으면_오차를_넘을_때만_안내한다() {
            Map<String, Object> validation = Map.of("localIncomeTaxRelativeRate", 0.5); // 임의 값
            assertThat(rule.evaluate(new Ctx().param("validation", validation)
                    .field(INCOME_TAX, 10_000).field(LOCAL_INCOME_TAX, 5_005).build())).isEmpty();
            assertThat(rule.evaluate(new Ctx().param("validation", validation)
                    .field(INCOME_TAX, 10_000).field(LOCAL_INCOME_TAX, 7_000).build())).hasSize(1);
        }
    }

    @Nested
    class 식대 {
        MealAllowanceRule rule = new MealAllowanceRule();

        @Test
        void 한도_수치가_없으면_검증중_안내만() {
            CheckContext ctx = new Ctx().field(MEAL_ALLOWANCE, 200_000).build();
            assertThat(rule.evaluate(ctx)).singleElement().satisfies(r -> {
                assertThat(r.severity()).isEqualTo(Severity.INFO);
                assertThat(r.message()).contains("검증 중");
            });
        }

        @Test
        void 한도를_넘으면_초과분을_안내한다() {
            CheckContext ctx = new Ctx().param(MealAllowanceRule.LIMIT_PARAMETER, 100_000) // 임의 값
                    .field(MEAL_ALLOWANCE, 150_000).build();
            assertThat(rule.evaluate(ctx)).singleElement()
                    .satisfies(r -> assertThat(r.message()).contains("50,000원"));
        }

        @Test
        void 식대가_없거나_0원이면_판단하지_않는다() {
            assertThat(rule.evaluate(new Ctx().build())).isEmpty();
            assertThat(rule.evaluate(new Ctx().field(MEAL_ALLOWANCE, 0).build())).isEmpty();
        }
    }

    @Nested
    class 중소기업감면 {
        SmeEmployeeTaxReductionRule rule = new SmeEmployeeTaxReductionRule();

        @Test
        void 중소기업_여부를_모르면_입력_요청() {
            assertThat(rule.evaluate(new Ctx().sme(null).build())).singleElement().satisfies(r -> {
                assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.NEED_INPUT_CODE);
                assertThat(r.taskTemplateKey()).isNull();
            });
        }

        @Test
        void 중소기업이_아니면_결과없음() {
            assertThat(rule.evaluate(new Ctx().sme(false).build())).isEmpty();
        }

        @Test
        void 중소기업이면_가능성_안내와_할일() {
            assertThat(rule.evaluate(new Ctx().sme(true).build())).singleElement().satisfies(r -> {
                assertThat(r.severity()).isEqualTo(Severity.WARNING);
                assertThat(r.message()).contains("일 수 있습니다");
                assertThat(r.taskTemplateKey()).isEqualTo("sme-reduction-application");
            });
        }
    }

    // ───────────────── V4(2026-v1) 규칙 수치 기반 테스트 ─────────────────
    // 아래 수치는 docs/RESEARCH/check-rules-2026.md와 V4 마이그레이션 값과 같다.

    static Map<String, Object> smeParams() {
        Map<String, Object> p = new HashMap<>();
        p.put("youthAgeMin", 15);
        p.put("youthAgeMax", 34);
        p.put("militaryDeductionMaxMonths", 72);
        p.put("youthRate", 0.9);
        p.put("youthYears", 5);
        p.put("annualCapWon", 2_000_000);
        p.put("employmentDeadline", "2026-12-31");
        p.put("appliedIncomeTaxRatioThreshold", null);
        return p;
    }

    static Map<String, Object> validationParams() {
        return Map.of(
                "localIncomeTaxRelativeRate", 0.1,
                "nontaxableMonthlyLimits", Map.of("meal", 200_000, "car", 200_000),
                "insuranceRates", Map.of(
                        "nationalPension", Map.of("rate", 0.0475, "baseBrackets", List.of(
                                Map.of("from", "2025-07", "to", "2026-06", "min", 400_000, "max", 6_370_000),
                                Map.of("from", "2026-07", "to", "2027-06", "min", 410_000, "max", 6_590_000))),
                        "healthInsurance", Map.of("rate", 0.03595),
                        "longTermCare", Map.of("ratioOfHealthInsurance", 0.1314),
                        "employmentInsurance", Map.of("rate", 0.009)));
    }

    static CheckContext sme(Integer birthYear, LocalDate joinedOn, Integer military, String period, LocalDate today,
                            Map<String, Object> smeParams, Integer incomeTax, Integer paymentTotal) {
        Map<PayslipFieldKey, Integer> fields = new EnumMap<>(PayslipFieldKey.class);
        if (incomeTax != null) fields.put(INCOME_TAX, incomeTax);
        if (paymentTotal != null) fields.put(PAYMENT_TOTAL, paymentTotal);
        Map<String, Object> params = new HashMap<>();
        params.put("smeEmployeeReduction", smeParams);
        return new CheckContext(period, birthYear, joinedOn, true, fields, params, today, military);
    }

    @Nested
    class 중소기업감면_2026 {
        SmeEmployeeTaxReductionRule rule = new SmeEmployeeTaxReductionRule();
        LocalDate today = LocalDate.of(2026, 11, 28);

        @Test
        void 청년이고_기간안이면_WARNING_할일_소득세_언급() {
            // 홍길동 샘플: 2022-03-02 입사, 2026-10 귀속, 소득세 98,520원. 1998년생 가정.
            List<RuleResult> results = rule.evaluate(
                    sme(1998, LocalDate.of(2022, 3, 2), 0, "2026-10", today, smeParams(), 98_520, 3_200_955));
            assertThat(results).singleElement().satisfies(r -> {
                assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.CODE);
                assertThat(r.severity()).isEqualTo(Severity.WARNING);
                assertThat(r.taskTemplateKey()).isEqualTo(SmeEmployeeTaxReductionRule.TASK_TEMPLATE_KEY);
                assertThat(r.message()).contains("98,520원").contains("2027년 3월까지").contains("경정청구");
            });
        }

        @Test
        void 출생연도나_입사일이_없으면_입력요청() {
            assertThat(rule.evaluate(sme(null, LocalDate.of(2026, 3, 2), 0, "2026-10", today, smeParams(), 50_000, 3_000_000)))
                    .singleElement().satisfies(r -> assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.NEED_PROFILE_CODE));
        }

        @Test
        void 나이가_명확히_넘으면_결과없음() {
            // 1985년생, 2026년 입사 → 만 40~41세
            assertThat(rule.evaluate(sme(1985, LocalDate.of(2026, 3, 2), 0, "2026-10", today, smeParams(), 50_000, 3_000_000))).isEmpty();
        }

        @Test
        void 병역기간을_빼면_청년() {
            // 1990년생, 2026년 입사 → 만 35~36세. 병역 24개월 빼면 33~34세 → 대상
            assertThat(rule.evaluate(sme(1990, LocalDate.of(2026, 3, 2), 24, "2026-10", today, smeParams(), 50_000, 3_000_000)))
                    .singleElement().satisfies(r -> assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.CODE));
        }

        @Test
        void 생일에_따라_갈리면_경계_안내() {
            // 1991년생, 2026년 입사 → 만 34~35세
            assertThat(rule.evaluate(sme(1991, LocalDate.of(2026, 3, 2), 0, "2026-10", today, smeParams(), 50_000, 3_000_000)))
                    .singleElement().satisfies(r -> {
                        assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.AGE_BOUNDARY_CODE);
                        assertThat(r.taskTemplateKey()).isNull();
                    });
        }

        @Test
        void 감면기간이_끝났으면_결과없음() {
            assertThat(rule.evaluate(sme(1998, LocalDate.of(2020, 3, 2), 0, "2026-10", today, smeParams(), 50_000, 3_000_000))).isEmpty();
        }

        @Test
        void 취업기한_뒤에_입사했으면_결과없음() {
            Map<String, Object> p = smeParams();
            p.put("employmentDeadline", "2025-12-31");
            assertThat(rule.evaluate(sme(2000, LocalDate.of(2026, 3, 2), 0, "2026-10", today, p, 50_000, 3_000_000))).isEmpty();
        }

        @Test
        void 비율기준이_있고_소득세가_낮으면_적용중_INFO() {
            Map<String, Object> p = smeParams();
            p.put("appliedIncomeTaxRatioThreshold", 0.005); // 임의 값
            assertThat(rule.evaluate(sme(2000, LocalDate.of(2026, 3, 2), 0, "2026-10", today, p, 5_000, 3_000_000)))
                    .singleElement().satisfies(r -> {
                        assertThat(r.ruleCode()).isEqualTo(SmeEmployeeTaxReductionRule.APPLIED_CODE);
                        assertThat(r.taskTemplateKey()).isNull();
                    });
        }
    }

    /** docs/SAMPLE_PAYSLIP/expected_values.json의 값. 2026 요율로 만든 샘플이므로 경고가 나오면 안 된다. */
    @Nested
    class 사대보험_2026 {
        InsuranceRule rule = new InsuranceRule();

        CheckContext ctx(Map<PayslipFieldKey, Integer> fields) {
            return new CheckContext("2026-10", null, null, null, fields, Map.of("validation", validationParams()),
                    LocalDate.of(2026, 11, 28));
        }

        @Test
        void 홍길동_샘플은_통과() {
            Map<PayslipFieldKey, Integer> f = new EnumMap<>(PayslipFieldKey.class);
            f.put(PAYMENT_TOTAL, 3_200_955); f.put(MEAL_ALLOWANCE, 200_000);
            f.put(NATIONAL_PENSION, 142_540); f.put(HEALTH_INSURANCE, 107_880);
            f.put(LONG_TERM_CARE, 14_170); f.put(EMPLOYMENT_INSURANCE, 27_000);
            assertThat(rule.evaluate(ctx(f))).isEmpty();
        }

        @Test
        void 김민지_샘플은_식대와_자가운전보조금을_빼고_통과() {
            Map<PayslipFieldKey, Integer> f = new EnumMap<>(PayslipFieldKey.class);
            f.put(PAYMENT_TOTAL, 4_651_200); f.put(MEAL_ALLOWANCE, 200_000); f.put(CAR_ALLOWANCE, 200_000);
            f.put(NATIONAL_PENSION, 201_930); f.put(HEALTH_INSURANCE, 152_830);
            f.put(LONG_TERM_CARE, 20_080); f.put(EMPLOYMENT_INSURANCE, 38_260);
            assertThat(rule.evaluate(ctx(f))).isEmpty();
        }

        @Test
        void 고용보험이_다르면_WARNING() {
            Map<PayslipFieldKey, Integer> f = new EnumMap<>(PayslipFieldKey.class);
            f.put(PAYMENT_TOTAL, 3_200_955); f.put(MEAL_ALLOWANCE, 200_000);
            f.put(EMPLOYMENT_INSURANCE, 32_000);
            assertThat(rule.evaluate(ctx(f))).singleElement().satisfies(r -> {
                assertThat(r.ruleCode()).isEqualTo("INSURANCE_MISMATCH_EMPLOYMENT_INSURANCE");
                assertThat(r.severity()).isEqualTo(Severity.WARNING);
                assertThat(r.message()).contains("27,000원").contains("5,000원 많아요");
            });
        }

        @Test
        void 국민연금은_상한을_적용하고_크게_달라도_INFO() {
            Map<PayslipFieldKey, Integer> f = new EnumMap<>(PayslipFieldKey.class);
            f.put(PAYMENT_TOTAL, 10_000_000);
            f.put(NATIONAL_PENSION, 313_020); // 6,590,000 × 4.75% = 313,025 → 313,020
            assertThat(rule.evaluate(ctx(f))).isEmpty();
            f.put(NATIONAL_PENSION, 200_000);
            assertThat(rule.evaluate(ctx(f))).singleElement()
                    .satisfies(r -> assertThat(r.severity()).isEqualTo(Severity.INFO));
        }

        @Test
        void 요율이_없거나_지급합계가_없으면_판단하지_않는다() {
            assertThat(new InsuranceRule().evaluate(new Ctx().field(EMPLOYMENT_INSURANCE, 1).build())).isEmpty();
        }
    }

    @Nested
    class 중도입사 {
        MidYearJoinRule rule = new MidYearJoinRule();

        CheckContext ctx(LocalDate joinedOn, String period) {
            return new CheckContext(period, 2000, joinedOn, null, Map.of(), Map.of(), LocalDate.of(2026, 11, 28));
        }

        @Test
        void 귀속연도_중간에_입사하면_INFO와_할일() {
            assertThat(rule.evaluate(ctx(LocalDate.of(2026, 3, 2), "2026-10"))).singleElement().satisfies(r -> {
                assertThat(r.severity()).isEqualTo(Severity.INFO);
                assertThat(r.taskTemplateKey()).isEqualTo(MidYearJoinRule.TASK_TEMPLATE_KEY);
                assertThat(r.message()).contains("2027년 5월");
            });
        }

        @Test
        void 이전_연도_입사나_1월1일_입사는_결과없음() {
            assertThat(rule.evaluate(ctx(LocalDate.of(2022, 3, 2), "2026-10"))).isEmpty();
            assertThat(rule.evaluate(ctx(LocalDate.of(2026, 1, 1), "2026-10"))).isEmpty();
        }
    }
}
