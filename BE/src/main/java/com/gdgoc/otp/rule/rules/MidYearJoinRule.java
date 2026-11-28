package com.gdgoc.otp.rule.rules;

import com.gdgoc.otp.finding.domain.Severity;
import com.gdgoc.otp.rule.engine.CheckContext;
import com.gdgoc.otp.rule.engine.CheckRule;
import com.gdgoc.otp.rule.engine.RuleResult;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 중도 입사자 연말정산 안내. 근거: docs/RESEARCH/check-rules-2026.md 5번.
 *
 * <p>명세서의 귀속 연도에 1월 2일 이후 입사했다면, 같은 해 입사 전 소득을 연말정산에 합산해야 할 수 있다.
 * 입사 전 소득이 있었는지는 명세서로 알 수 없으므로 단정하지 않고 INFO + 확인할 일로 안내한다.</p>
 */
@Component
@Order(60)
public class MidYearJoinRule implements CheckRule {

    public static final String CODE = "MID_YEAR_JOIN_PRIOR_INCOME";
    public static final String TASK_TEMPLATE_KEY = "prior-income-receipt";

    @Override
    public List<RuleResult> evaluate(CheckContext context) {
        LocalDate joinedOn = context.joinedOn();
        if (joinedOn == null || context.payPeriod() == null) {
            return List.of();
        }
        int taxYear = Integer.parseInt(context.payPeriod().substring(0, 4));
        if (joinedOn.getYear() != taxYear || joinedOn.getDayOfYear() == 1) {
            return List.of();
        }
        return List.of(RuleResult.withTask(CODE, Severity.INFO,
                ("%d년 %d월에 입사했어요. 올해 입사 전에 다른 회사(4대보험 가입)에서 일했다면 그 회사의 근로소득 원천징수영수증을 "
                        + "연말정산 때 지금 회사에 내야 해요. 못 냈다면 %d년 5월 종합소득세 신고로 합산해야 해요. "
                        + "일용직 알바 소득은 보통 합산하지 않고, 3.3%%를 떼고 받은 소득은 5월 종합소득세 신고 대상이에요.")
                        .formatted(joinedOn.getYear(), joinedOn.getMonthValue(), taxYear + 1),
                TASK_TEMPLATE_KEY));
    }
}
