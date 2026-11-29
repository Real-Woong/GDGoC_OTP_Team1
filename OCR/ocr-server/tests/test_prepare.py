"""1단계(파일 검증, PDF 처리) 테스트. OCR 없이 빠르게 돈다.

입력 파일은 저장소에 커밋된 docs/SAMPLE_PAYSLIP의 가짜 명세서를 쓴다.
비밀번호 PDF와 PNG·JPG는 따로 커밋하지 않고, 테스트 중에 그 PDF로 만든다.
"""

import io
from pathlib import Path

import pypdfium2 as pdfium
import pytest
from pypdf import PdfReader, PdfWriter

from ocr.prepare import PrepareError, prepare

SAMPLE_PDF = Path(__file__).resolve().parents[3] / "docs" / "SAMPLE_PAYSLIP" / "payslip_01_hong_gildong.pdf"
PASSWORD = "990101"

pytestmark = pytest.mark.skipif(not SAMPLE_PDF.exists(), reason="docs/SAMPLE_PAYSLIP이 없음")


@pytest.fixture(scope="module")
def pdf_bytes() -> bytes:
    return SAMPLE_PDF.read_bytes()


@pytest.fixture(scope="module")
def encrypted_pdf(pdf_bytes) -> bytes:
    writer = PdfWriter()
    for page in PdfReader(io.BytesIO(pdf_bytes)).pages:
        writer.add_page(page)
    writer.encrypt(user_password=PASSWORD, owner_password=None, algorithm="AES-256")
    buf = io.BytesIO()
    writer.write(buf)
    return buf.getvalue()


def to_image(pdf_bytes: bytes, fmt: str) -> bytes:
    pdf = pdfium.PdfDocument(pdf_bytes)
    try:
        image = pdf[0].render(scale=1).to_pil().convert("RGB")
    finally:
        pdf.close()
    buf = io.BytesIO()
    image.save(buf, format="JPEG" if fmt == "jpg" else "PNG")
    return buf.getvalue()


def error_code(data, password=None):
    with pytest.raises(PrepareError) as e:
        prepare(data, pdf_password=password)
    return e.value.code, e.value.http_status


def test_digital_pdf(pdf_bytes):
    doc = prepare(pdf_bytes)
    assert doc.source_format == "pdf" and doc.page_count == 1 and doc.has_text_layer


def test_encrypted_pdf_flow(encrypted_pdf):
    assert error_code(encrypted_pdf) == ("PDF_PASSWORD_REQUIRED", 428)
    assert error_code(encrypted_pdf, "000000") == ("PDF_PASSWORD_INVALID", 428)
    doc = prepare(encrypted_pdf, pdf_password=PASSWORD)
    assert doc.encrypted and doc.page_count == 1


@pytest.mark.parametrize("fmt", ["png", "jpg"])
def test_images(pdf_bytes, fmt):
    doc = prepare(to_image(pdf_bytes, fmt))
    assert doc.source_format == fmt and doc.page_count == 1


@pytest.mark.parametrize("name,data,expected", [
    ("HEIC", b"\x00\x00\x00\x18ftypheic" + b"\x00" * 64, ("UNSUPPORTED_FORMAT", 415)),
    ("텍스트", b"hello", ("UNSUPPORTED_FORMAT", 415)),
    ("10MB 초과", b"%PDF-" + b"0" * (11 * 1024 * 1024), ("FILE_TOO_LARGE", 413)),
    ("깨진 PDF", b"%PDF-1.7 broken", ("CORRUPTED_FILE", 400)),
], ids=lambda x: x if isinstance(x, str) else "")
def test_rejected_files(name, data, expected):
    assert error_code(data) == expected
