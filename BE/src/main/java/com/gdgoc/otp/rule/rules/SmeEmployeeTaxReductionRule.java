package com.gdgoc.otp.rule.rules;

import com.gdgoc.otp.finding.domain.Severity;
import com.gdgoc.otp.payslip.domain.PayslipFieldKey;
import com.gdgoc.otp.rule.engine.CheckContext;
import com.gdgoc.otp.rule.engine.CheckRule;
import com.gdgoc.otp.rule.engine.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 중소기업 취업자 소득세 감면(조세특례제한법 제30조) 점검. 이 서비스의 핵심 차별 기능이다.
 * 근거와 확인 수준: docs/RESEARCH/check-rules-2026.md 1번.
 *
 * <p>필요한 규칙 수치: parameters.smeEmployeeReduction. 없으면(V2 데모 버전) 예전처럼 "가능성 안내 + 할 일"만 한다.</p>
 *
 * <p>판정 순서(수치가 있을 때):</p>
 * <ol>
 *   <li>중소기업 여부 모름 → INFO 입력 요청 / 아님 → 결과 없음</li>
 *   <li>출생연도·입사일 모름 → INFO 입력 요청</li>
 *   <li>입사일이 취업 기한(employmentDeadline)보다 늦음 → 결과 없음</li>
 *   <li>입사 시점 나이(병역 기간 차감)가 청년 범위 밖 → 결과 없음, 경계(생일에 따라 갈림) → INFO</li>
 *   <li>귀속월이 감면기간(입사일 + youthYears년) 뒤 → 결과 없음</li>
 *   <li>대상 → 명세서 소득세를 근거로 WARNING + 신청 할 일.
 *       appliedIncomeTaxRatioThreshold가 있고 소득세 비율이 그 이하이면 "적용 중인 것 같다"는 INFO로 바꾼다.</li>
 * </ol>
 *
 * <p>나이 계산 한계: 출생"연도"만 있으므로 만 나이는 (입사연도 − 출생연도 − 1) 또는 (입사연도 − 출생연도)다.
 * 두 값이 판정을 가르면 단정하지 않고 "경계" 안내를 낸다.</p>
 */
@Component
@Order(50)
public class SmeEmployeeTaxReductionRule implements CheckRule {

    public static final String CODE = "SME_EMPLOYEE_TAX_REDUCTION";
    public static final String APPLIED_CODE = "SME_EMPLOYEE_TAX_REDUCTION_APPLIED";
    public static final String NEED_INPUT_CODE = "SME_EMPLOYEE_STATUS_UNKNOWN";
    public static final String NEED_PROFILE_CODE = "SME_EMPLOYEE_PROFILE_NEEDED";
    public static final String AGE_BOUNDARY_CODE = "SME_EMPLOYEE_AGE_BOUNDARY";
    /** 할 일 템플릿 키(V2 시드, V4에서 기한 규칙 확정). */
    public static final String TASK_TEMPLATE_KEY = "sme-reduction-application";

    @Override
    public List<RuleResult> evaluate(CheckContext context) {
        Boolean isSme = context.isSmeEmployee();
        if (isSme == null) {
            return List.of(RuleResult.of(NEED_INPUT_CODE, Severity.INFO,
                    "중소기업 재직 여부를 내 정보에 입력하면 중소기업 취업자 소득세 감면 대상인지 점검해 드릴게요."));
        }
        if (!isSme) {
            return List.of();
        }

        Optional<Map<String, Object>> params = context.objectParameter("smeEmployeeReduction");
        if (params.isEmpty()) {
            return List.of(RuleResult.withTask(CODE, Severity.WARNING,
                    "중소기업 취업자 소득세 감면 대상일 수 있습니다. 감면은 회사에 신청서를 내야 적용되므로, 신청했는지 급여 담당자에게 확인해 보세요. (나이·기간 등 세부 요건은 아직 검증 중입니다)",
                    TASK_TEMPLATE_KEY));
        }
        Map<String, Object> p = params.get();

        LocalDate joinedOn = context.joinedOn();
        Integer birthYear = context.birthYear();
        if (joinedOn == null || birthYear == null) {
            return List.of(RuleResult.of(NEED_PROFILE_CODE, Severity.INFO,
                    "출생연도와 입사일을 내 정보에 입력하면 중소기업 취업자 소득세 감면 대상인지 점검해 드릴게요."));
        }

        Optional<LocalDate> deadline = Params.string(p, "employmentDeadline").map(LocalDate::parse);
        if (deadline.isPresent() && joinedOn.isAfter(deadline.get())) {
            return List.of();
        }

        // 나이: 입사 시점 만 나이 범위 [upper-1, upper]에서 병역 기간(최대치까지)을 뺀다.
        int maxMilitary = Params.number(p, "militaryDeductionMaxMonths").map(Number::intValue).orElse(72);
        int militaryMonths = Math.min(Math.max(0, Optional.ofNullable(context.militaryServiceMonths()).orElse(0)), maxMilitary);
        double upperAge = (joinedOn.getYear() - birthYear) - militaryMonths / 12.0;
        double lowerAge = upperAge - 1;
        int ageMin = Params.number(p, "youthAgeMin").map(Number::intValue).orElse(15);
        int ageMax = Params.number(p, "youthAgeMax").map(Number::intValue).orElse(34);
        if (lowerAge > ageMax || upperAge < ageMin) {
            return List.of();
        }
        if (upperAge > ageMax) {
            return List.of(RuleResult.of(AGE_BOUNDARY_CODE, Severity.INFO,
                    "생일에 따라 중소기업 취업자 소득세 감면(청년, 입사 당시 만 %d세 이하) 대상 여부가 달라져요. 근로계약일 기준 만 나이를 확인해 보세요. 병역을 마쳤다면 내 정보에 병역 기간을 입력하면 나이에서 빼고 계산해요."
                            .formatted(ageMax)));
        }

        int years = Params.number(p, "youthYears").map(Number::intValue).orElse(5);
        YearMonth period = YearMonth.parse(context.payPeriod());
        LocalDate periodEnd = YearMonth.from(joinedOn.plusYears(years)).atEndOfMonth();
        if (period.atDay(1).isAfter(periodEnd)) {
            return List.of();
        }

        int ratePercent = (int) Math.round(Params.number(p, "youthRate").map(Number::doubleValue).orElse(0.9) * 100);
        Optional<Integer> incomeTax = context.amount(PayslipFieldKey.INCOME_TAX);

        // 소득세 비율 기준이 검증돼 있으면 "이미 적용 중"을 걸러낸다.
        Optional<Number> threshold = Params.number(p, "appliedIncomeTaxRatioThreshold");
        Optional<Integer> paymentTotal = context.amount(PayslipFieldKey.PAYMENT_TOTAL).filter(v -> v > 0);
        if (threshold.isPresent() && incomeTax.isPresent() && paymentTotal.isPresent()
                && (double) incomeTax.get() / paymentTotal.get() <= threshold.get().doubleValue()) {
            return List.of(RuleResult.of(APPLIED_CODE, Severity.INFO,
                    "이번 달 소득세(%s)를 보면 중소기업 취업자 감면이 적용되고 있는 것 같아요. 감면은 %s까지 받을 수 있어요."
                            .formatted(Won.format(incomeTax.get()), periodText(periodEnd))));
        }

        StringBuilder message = new StringBuilder()
                .append("중소기업 취업자 소득세 감면 대상일 수 있어요. 청년은 입사일부터 %d년(%s까지) 소득세의 %d%%를 연 %s 한도로 감면받아요."
                        .formatted(years, periodText(periodEnd), ratePercent,
                                Won.format(Params.number(p, "annualCapWon").map(Number::longValue).orElse(2_000_000L))));
        if (incomeTax.isPresent() && incomeTax.get() > 0) {
            message.append(" 감면이 적용 중이라면 매달 소득세가 원래의 약 %d%% 수준으로 줄어요. 이번 달 소득세(%s)가 감면된 금액인지 급여 담당자에게 확인해 보세요."
                    .formatted(100 - ratePercent, Won.format(incomeTax.get())));
        } else {
            message.append(" 감면은 회사에 신청서를 내야 적용되니, 신청했는지 급여 담당자에게 확인해 보세요.");
        }

        LocalDate applicationDue = YearMonth.from(joinedOn).plusMonths(1).atEndOfMonth();
        if (context.today().isAfter(applicationDue)) {
            message.append(" 신청 기한(입사 다음 달 말일)이 지났어도 지금 신청할 수 있고, 이미 낸 세금은 연말정산이나 경정청구(5년 이내)로 돌려받을 수 있어요.");
        }
        return List.of(RuleResult.withTask(CODE, Severity.WARNING, message.toString(), TASK_TEMPLATE_KEY));
    }

    private static String periodText(LocalDate date) {
        return "%d년 %d월".formatted(date.getYear(), date.getMonthValue());
    }
}
