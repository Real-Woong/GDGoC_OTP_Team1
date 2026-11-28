package com.gdgoc.otp.rule.rules;

import com.gdgoc.otp.finding.domain.Severity;
import com.gdgoc.otp.payslip.domain.PayslipFieldKey;
import com.gdgoc.otp.rule.engine.CheckContext;
import com.gdgoc.otp.rule.engine.CheckRule;
import com.gdgoc.otp.rule.engine.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 4대보험 근로자 부담분 검증. 근거: docs/RESEARCH/check-rules-2026.md 2번.
 *
 * <p>필요한 규칙 수치: parameters.validation.insuranceRates (+ nontaxableMonthlyLimits). 없으면 아무것도 하지 않는다.</p>
 *
 * <p>기준 금액 = 지급합계 − 비과세(식대·자가운전보조금, 각각 한도까지). 보험료는 10원 미만을 버린다.</p>
 *
 * <p>정확도 차이를 반영해 두 갈래로 나눈다.</p>
 * <ul>
 *   <li>고용보험·장기요양: 매달 실제 보수 / 건강보험료에 비례하므로 거의 정확히 맞아야 한다 → 어긋나면 WARNING.</li>
 *   <li>국민연금·건강보험: 이번 달 급여가 아니라 신고된 기준소득월액·보수월액으로 계산한다.
 *       수당·상여가 있으면 달라질 수 있으므로 허용 오차를 크게 두고, 넘어도 INFO로만 안내한다.</li>
 * </ul>
 */
@Component
@Order(35)
public class InsuranceRule implements CheckRule {

    public static final String CODE_PREFIX = "INSURANCE_MISMATCH_";

    private static final long ABS_TOLERANCE = 10;

    @Override
    public List<RuleResult> evaluate(CheckContext context) {
        Optional<Map<String, Object>> validation = context.objectParameter("validation");
        Optional<Map<String, Object>> rates = validation.flatMap(v -> Params.object(v, "insuranceRates"));
        Optional<Integer> paymentTotal = context.amount(PayslipFieldKey.PAYMENT_TOTAL).filter(v -> v > 0);
        if (rates.isEmpty() || paymentTotal.isEmpty()) {
            return List.of();
        }
        Map<String, Object> r = rates.get();
        long base = taxableBase(context, paymentTotal.get(), validation.get());

        List<RuleResult> results = new ArrayList<>();

        // 국민연금: 기준소득월액 상·하한 적용
        Params.object(r, "nationalPension").ifPresent(np -> Params.number(np, "rate").ifPresent(rate -> {
            long pensionBase = clampToBracket(base, np, context.payPeriod());
            check(context, PayslipFieldKey.NATIONAL_PENSION, "국민연금", floor10(pensionBase * rate.doubleValue()),
                    0.1, Severity.INFO, results,
                    " 국민연금은 이번 달 급여가 아니라 입사 때 신고한 기준소득월액으로 계산해서 수당·상여가 있으면 다를 수 있어요.");
        }));

        // 건강보험
        Params.object(r, "healthInsurance").flatMap(hi -> Params.number(hi, "rate")).ifPresent(rate ->
                check(context, PayslipFieldKey.HEALTH_INSURANCE, "건강보험", floor10(base * rate.doubleValue()),
                        0.1, Severity.INFO, results,
                        " 건강보험은 신고된 보수월액으로 계산해서 이번 달 급여와 다를 수 있어요."));

        // 장기요양: 명세서의 건강보험료 × 비율
        Params.object(r, "longTermCare").flatMap(ltc -> Params.number(ltc, "ratioOfHealthInsurance")).ifPresent(ratio ->
                context.amount(PayslipFieldKey.HEALTH_INSURANCE).filter(v -> v > 0).ifPresent(hi ->
                        check(context, PayslipFieldKey.LONG_TERM_CARE, "장기요양보험", floor10(hi * ratio.doubleValue()),
                                0.005, Severity.WARNING, results, " 장기요양보험은 건강보험료에 정해진 비율을 곱해서 나와요.")));

        // 고용보험
        Params.object(r, "employmentInsurance").flatMap(ei -> Params.number(ei, "rate")).ifPresent(rate ->
                check(context, PayslipFieldKey.EMPLOYMENT_INSURANCE, "고용보험", floor10(base * rate.doubleValue()),
                        0.02, Severity.WARNING, results, " 고용보험은 매달 실제 보수(비과세 제외)에 요율을 곱해요."));

        return results;
    }

    /** 실제 공제액이 명세서에 있을 때만 비교한다. 0원·빈칸은 가입 대상이 아닐 수 있어 판단하지 않는다. */
    private void check(CheckContext context, PayslipFieldKey key, String name, long expected, double relTolerance,
                       Severity severity, List<RuleResult> results, String hint) {
        Optional<Integer> actual = context.amount(key).filter(v -> v > 0);
        if (actual.isEmpty()) {
            return;
        }
        long diff = actual.get() - expected;
        long tolerance = Math.max(ABS_TOLERANCE, Math.round(expected * relTolerance));
        if (Math.abs(diff) <= tolerance) {
            return;
        }
        results.add(RuleResult.of(CODE_PREFIX + key.name(), severity,
                "%s 공제액(%s)이 2026년 요율로 계산한 값(약 %s)보다 %s %s.%s 금액을 잘못 읽었는지 확인하고, 맞다면 급여 담당자에게 공제 기준을 물어보세요."
                        .formatted(name, Won.format(actual.get()), Won.format(expected), Won.format(Math.abs(diff)),
                                diff > 0 ? "많아요" : "적어요", hint)));
    }

    /** 지급합계에서 비과세 식대·자가운전보조금(각 한도까지)을 뺀다. */
    private static long taxableBase(CheckContext context, int paymentTotal, Map<String, Object> validation) {
        Map<String, Object> limits = Params.object(validation, "nontaxableMonthlyLimits").orElse(Map.of());
        long meal = Math.min(context.amount(PayslipFieldKey.MEAL_ALLOWANCE).orElse(0),
                Params.number(limits, "meal").map(Number::longValue).orElse(0L));
        long car = Math.min(context.amount(PayslipFieldKey.CAR_ALLOWANCE).orElse(0),
                Params.number(limits, "car").map(Number::longValue).orElse(0L));
        return Math.max(0, paymentTotal - meal - car);
    }

    /** 귀속월에 해당하는 국민연금 기준소득월액 상·하한을 적용한다. 구간이 없으면 그대로. */
    @SuppressWarnings("unchecked")
    private static long clampToBracket(long base, Map<String, Object> np, String payPeriod) {
        if (!(np.get("baseBrackets") instanceof List<?> brackets)) {
            return base;
        }
        for (Object item : brackets) {
            if (!(item instanceof Map<?, ?> raw)) {
                continue;
            }
            Map<String, Object> bracket = (Map<String, Object>) raw;
            String from = Params.string(bracket, "from").orElse("0000-00");
            String to = Params.string(bracket, "to").orElse("9999-12");
            if (payPeriod.compareTo(from) >= 0 && payPeriod.compareTo(to) <= 0) {
                long min = Params.number(bracket, "min").map(Number::longValue).orElse(0L);
                long max = Params.number(bracket, "max").map(Number::longValue).orElse(Long.MAX_VALUE);
                return Math.min(Math.max(base, min), max);
            }
        }
        return base;
    }

    private static long floor10(double amount) {
        return (long) Math.floor(amount / 10) * 10;
    }
}
