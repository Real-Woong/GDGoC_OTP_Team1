-- =====================================================================
-- V4: 2026 점검 규칙 수치 (리서치: docs/RESEARCH/check-rules-2026.md)
--
-- 상태는 여전히 DRAFT다. 값은 공단 발표·법령·해설을 교차 확인했지만 원문 대조가 남아 있다.
-- 점검 API는 같은 연도의 가장 최근 버전(id 최대)을 쓰므로, 이 행이 V2 데모 행 대신 쓰인다.
-- V2 파일은 고치지 않는다(Flyway 체크섬이 바뀌면 이미 적용된 DB에서 앱이 켜지지 않는다).
-- =====================================================================

-- 중소기업 감면 나이 계산용: 병역 이행 기간(개월). 최대 6년까지 나이에서 뺀다.
ALTER TABLE users ADD COLUMN military_service_months INTEGER;

INSERT INTO tax_rule_version (created_at, updated_at, tax_year, version, status, parameters, source_url)
VALUES (now(), now(), 2026, '2026-v1', 'DRAFT',
        '{
          "schemaVersion": "2026-v1",
          "mealAllowanceNonTaxableLimit": 200000,
          "smeEmployeeReduction": {
            "youthAgeMin": 15,
            "youthAgeMax": 34,
            "militaryDeductionMaxMonths": 72,
            "youthRate": 0.9,
            "youthYears": 5,
            "annualCapWon": 2000000,
            "employmentDeadline": "2026-12-31",
            "appliedIncomeTaxRatioThreshold": null
          },
          "validation": {
            "localIncomeTaxRelativeRate": 0.1,
            "nontaxableMonthlyLimits": { "meal": 200000, "car": 200000 },
            "insuranceRates": {
              "nationalPension": {
                "rate": 0.0475,
                "baseBrackets": [
                  { "from": "2025-07", "to": "2026-06", "min": 400000, "max": 6370000 },
                  { "from": "2026-07", "to": "2027-06", "min": 410000, "max": 6590000 }
                ]
              },
              "healthInsurance": { "rate": 0.03595 },
              "longTermCare": { "ratioOfHealthInsurance": 0.1314 },
              "employmentInsurance": { "rate": 0.009 }
            }
          },
          "sources": {
            "smeEmployeeReduction": "https://www.law.go.kr/LSW/lsLinkCommonInfo.do?lsJoLnkSeq=1019876681",
            "healthInsurance": "https://www.nhis.or.kr/renewal_popup/poster/20260204_poster_longdesc_1.html",
            "longTermCare": "https://www.korea.kr/news/policyNewsView.do?newsId=148974757"
          }
        }'::jsonb,
        'https://www.law.go.kr/LSW/lsLinkCommonInfo.do?lsJoLnkSeq=1019876681');

-- 감면 신청 기한: 취업일이 속하는 달의 다음 달 말일 (여러 해설 일치, 원문 대조 필요)
UPDATE task_template
SET due_rule    = 'END_OF_MONTH_AFTER_JOIN',
    description = '회사 급여 담당자에게 중소기업 취업자 소득세 감면신청서(조세특례제한법 시행규칙 별지 제11호서식)를 낸다. 기한이 지나도 신청할 수 있고, 이미 낸 세금은 연말정산이나 경정청구로 돌려받을 수 있다.',
    updated_at  = now()
WHERE key = 'sme-reduction-application';

INSERT INTO task_template (created_at, updated_at, key, title, description, due_rule)
VALUES (now(), now(), 'prior-income-receipt',
        '이전 직장 근로소득 원천징수영수증 챙기기',
        '올해 입사 전에 다른 회사(상용직)에서 받은 근로소득이 있으면 그 회사의 원천징수영수증을 연말정산 때 현재 회사에 낸다. 못 냈다면 다음 해 5월 종합소득세 신고로 합산한다.',
        'NONE');
