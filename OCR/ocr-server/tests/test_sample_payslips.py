"""docs/SAMPLE_PAYSLIP의 가짜 급여명세서 4건으로 전체 파이프라인을 확인하는 통합 테스트.

기대 값은 docs/SAMPLE_PAYSLIP/README.md의 '기대 표준 필드 값' 표(14개 × 4건 = 56개)와 같다.
실제 OCR을 하므로 느리다(1장 약 10초).

실행: .venv/bin/python -m pytest -m slow tests/test_sample_payslips.py
"""

import json
import re
from pathlib import Path

import pytest

from ocr.pipeline import run

SAMPLES = Path(__file__).resolve().parents[3] / "docs" / "SAMPLE_PAYSLIP"
N = None

# (파일, 표준 필드 기대 값, 사전에 없어 unmapped로 가야 하는 항목, 귀속월)
CASES = {
    "payslip_01_hong_gildong.pdf": (
        dict(base_salary=2800000, meal_allowance=200000, car_allowance=N, overtime_pay=200955, bonus=N,
             payment_total=3200955, national_pension=142540, health_insurance=107880, long_term_care=14170,
             employment_insurance=27000, income_tax=98520, local_income_tax=9850, deduction_total=399960,
             net_pay=2800995),
        [], "2026-10"),
    "payslip_02_kim_minji.pdf": (
        dict(base_salary=3500000, meal_allowance=200000, car_allowance=200000, overtime_pay=251200, bonus=500000,
             payment_total=4651200, national_pension=201930, health_insurance=152830, long_term_care=20080,
             employment_insurance=38260, income_tax=312640, local_income_tax=31260, deduction_total=757000,
             net_pay=3894200),
        [], "2026-10"),
    "payslip_03_kim_minsu.pdf": (
        dict(base_salary=1238400, meal_allowance=N, car_allowance=N, overtime_pay=41280, bonus=N,
             payment_total=1486080, national_pension=N, health_insurance=N, long_term_care=N,
             employment_insurance=13370, income_tax=0, local_income_tax=0, deduction_total=13370,
             net_pay=1472710),
        [("주휴수당", 206400)], "2026-10"),
    "payslip_04_park_yesi.pdf": (
        dict(base_salary=2600000, meal_allowance=200000, car_allowance=N, overtime_pay=398080, bonus=300000,
             payment_total=3598080, national_pension=161400, health_insurance=122160, long_term_care=16050,
             employment_insurance=30580, income_tax=87310, local_income_tax=8730, deduction_total=436230,
             net_pay=3161850),
        [("가족수당", 100000), ("노동조합비", 10000)], None),
}

pytestmark = [
    pytest.mark.slow,
    pytest.mark.skipif(not SAMPLES.exists(), reason="docs/SAMPLE_PAYSLIP이 없음"),
]


@pytest.fixture(scope="module", params=list(CASES), ids=lambda f: f[8:-4])
def case(request):
    name = request.param
    expected_join = json.loads((SAMPLES / "expected_values.json").read_text(encoding="utf-8"))[name[8:10]]["join_date"]
    return name, run((SAMPLES / name).read_bytes()), (*CASES[name], expected_join)


def test_standard_fields(case):
    _, result, (fields, _, _, _) = case
    assert {k: f["value"] for k, f in result["fields"].items()} == fields


def test_unmapped_items(case):
    _, result, (_, unmapped, _, _) = case
    got = sorted((re.sub(r"\s+", "", u["source_label"]), u["value"]) for u in result["unmapped_items"])
    assert got == sorted(unmapped)


def test_pay_period(case):
    _, result, (_, _, period, _) = case
    assert result["pay_period"] == period


def test_join_date(case):
    _, result, (_, _, _, join) = case
    assert result["join_date"]["value"] == join


def test_no_sum_or_category_warnings(case):
    """샘플은 합계가 모두 맞으므로 합계·분류 경고가 나오면 안 된다. 인식 신뢰도 경고만 허용."""
    _, result, _ = case
    warnings = {c["code"] for c in result["validation"]["checks"] if c["level"] == "warning"}
    assert warnings <= {"FIELD_NEEDS_REVIEW"}, warnings
