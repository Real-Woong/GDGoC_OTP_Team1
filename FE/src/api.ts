import { QueryClient } from "@tanstack/react-query";

export const groups = [
  {
    title: "지급 내역",
    keys: [
      "base_salary",
      "meal_allowance",
      "car_allowance",
      "overtime_pay",
      "bonus",
      "payment_total",
    ],
  },
  {
    title: "공제 내역",
    keys: [
      "national_pension",
      "health_insurance",
      "long_term_care",
      "employment_insurance",
      "income_tax",
      "local_income_tax",
      "deduction_total",
    ],
  },
  { title: "실수령액", keys: ["net_pay"] },
] as const;
export type Key = (typeof groups)[number]["keys"][number];
export interface User {
  id: number;
  birthYear: number | null;
  joinedOn: string | null;
  isSmeEmployee: boolean | null;
  militaryServiceMonths: number | null;
  termsVersion: string | null;
  consentedAt: string | null;
  hasConsented: boolean;
}
export interface Summary {
  id: number;
  payPeriod: string;
  createdAt: string;
  companyName: string | null;
}
export interface Field {
  key: Key;
  label: string;
  value: number | null;
  confidence: number | null;
  sourceLabel: string | null;
  status: "OK" | "NEEDS_REVIEW" | "MISSING";
  userConfirmed: boolean;
}
export interface Detail extends Summary {
  joinDate: string | null;
  fields: Field[];
  unmappedItems: { label: string; amount: number | null }[];
  warnings: { field: Key | null; reason: string }[];
  fullyConfirmed: boolean;
}
export type Severity = "INFO" | "WARNING" | "CRITICAL";
export interface Finding {
  id: number;
  ruleCode: string;
  severity: Severity;
  message: string;
  isEstimate: boolean;
  ruleVersion: string;
  createdAt: string;
}
export interface Task {
  id: number;
  templateKey: string;
  title: string;
  description: string | null;
  status: "TODO" | "DONE" | "NOT_APPLICABLE";
  dueOn: string | null;
  overdue: boolean;
  findingId: number | null;
}
export interface CheckResult {
  payslipId: number;
  ruleVersion: string;
  ruleStatus: "DRAFT" | "VERIFIED";
  findings: Finding[];
  createdTasks: Task[];
}
export class ApiError extends Error {
  constructor(
    public code: string,
    message: string,
    public fieldErrors: { field: string; reason: string }[] = [],
  ) {
    super(message);
  }
}
export const cache = new QueryClient({
  defaultOptions: {
    queries: { retry: false, staleTime: 30000, refetchOnWindowFocus: false },
    mutations: { retry: false, gcTime: 0 },
  },
});
// crypto.randomUUID는 HTTPS·localhost(보안 컨텍스트)에서만 있다.
// Tailscale IP나 같은 Wi-Fi의 http://192.168.x.x로 접속하면 없으므로 getRandomValues로 만든다.
function newId() {
  if (typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const b = crypto.getRandomValues(new Uint8Array(16));
  b[6] = (b[6] & 0x0f) | 0x40; // UUID v4
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}
export function subject() {
  let id: string | null;
  try {
    id = localStorage.getItem("otp.subject");
  } catch {
    throw new Error("브라우저 저장소를 허용한 뒤 다시 시도해 주세요.");
  }
  if (!id) {
    id = newId();
    try {
      localStorage.setItem("otp.subject", id);
    } catch {
      throw new Error("브라우저 저장소를 허용한 뒤 다시 시도해 주세요.");
    }
  }
  return id;
}
export const detailKey = (id: string | number) => [
  "payslip",
  subject(),
  String(id),
];
export const listKey = () => ["payslips", subject()];
export const meKey = () => ["me", subject()];
export const findingsKey = (id: string | number) => [
  "findings",
  subject(),
  String(id),
];
export const tasksKey = () => ["tasks", subject()];
const base = (
  import.meta.env.VITE_API_BASE_URL || "http://localhost:8080"
).replace(/\/$/, "");
export async function api<T>(
  path: string,
  method = "GET",
  body?: FormData | object,
): Promise<T> {
  const headers: Record<string, string> = { "X-User-Subject": subject() };
  const form = body instanceof FormData;
  if (body && !form) headers["Content-Type"] = "application/json";
  let response: Response;
  try {
    response = await fetch(base + "/api/" + path, {
      method,
      headers,
      body: form ? body : JSON.stringify(body),
      signal: AbortSignal.timeout(45000),
    });
  } catch {
    throw new ApiError(
      "CONNECTION",
      "서버 응답을 받지 못했어요. 연결 상태를 확인해 주세요.",
    );
  }
  const data = await response.json().catch(() => {
    throw new ApiError("CONNECTION", "서버 응답을 읽지 못했어요.");
  });
  if (!response.ok) {
    if (data.code === "TERMS_NOT_AGREED")
      cache.setQueryData<User>(
        meKey(),
        (u) => u && { ...u, hasConsented: false },
      );
    throw new ApiError(
      data.code,
      data.message || "요청을 처리하지 못했어요.",
      data.fieldErrors,
    );
  }
  return data;
}
export function remember(d: Detail) {
  cache.setQueryData(detailKey(d.id), d);
  void cache.invalidateQueries({ queryKey: listKey() });
}
export const month = (s: string) =>
  s.slice(0, 4) + "년 " + Number(s.slice(5)) + "월";
export const money = (n: number) => "₩" + n.toLocaleString("ko-KR");
export const day = (s: string) => {
  const [y, m, d] = s.split("-").map(Number);
  return y + "년 " + m + "월 " + d + "일";
};
