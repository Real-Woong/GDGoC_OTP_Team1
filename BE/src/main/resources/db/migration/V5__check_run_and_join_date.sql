-- V5: 점검 회차 + 명세서 입사일 후보
--
-- check_finding.run_no: 같은 명세서를 다시 점검할 때마다 1씩 늘어난다.
--   결과 조회는 마지막 회차만 돌려준다(지난 회차에만 있던 경고가 화면에 남지 않도록).
--   기존 행은 모두 1회차가 된다(로컬 개발 데이터만 해당).
ALTER TABLE check_finding ADD COLUMN run_no INTEGER NOT NULL DEFAULT 1;
CREATE INDEX idx_check_finding_payslip_run ON check_finding (payslip_id, run_no);

-- payslip.join_date: OCR이 명세서에서 찾은 입사일 후보. 확정값은 사용자가 확인한 뒤 users.joined_on에 저장한다.
ALTER TABLE payslip ADD COLUMN join_date DATE;
