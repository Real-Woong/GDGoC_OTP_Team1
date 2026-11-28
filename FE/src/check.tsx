import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import {
  AlertTriangle,
  CalendarClock,
  Info,
  ListChecks,
  SearchCheck,
  UserRound,
} from "lucide-react";
import {
  api,
  cache,
  day,
  findingsKey,
  meKey,
  tasksKey,
  type CheckResult,
  type Finding,
  type Task,
  type User,
} from "./api";
import { Hero, Loading, Problem } from "./ui";

/** 점검을 다시 할 때마다 결과가 쌓이므로, 규칙별로 가장 최근 결과만 남긴다. */
function latest(findings: Finding[]) {
  const byCode = new Map<string, Finding>();
  for (const f of findings) {
    const prev = byCode.get(f.ruleCode);
    if (!prev || prev.id < f.id) byCode.set(f.ruleCode, f);
  }
  const rank = { CRITICAL: 0, WARNING: 1, INFO: 2 } as const;
  return [...byCode.values()].sort(
    (a, b) => rank[a.severity] - rank[b.severity] || a.id - b.id,
  );
}

function FindingRow({ f }: { f: Finding }) {
  const warn = f.severity !== "INFO";
  return (
    <div className={"finding " + (warn ? "warn" : "")}>
      {warn ? <AlertTriangle size={19} /> : <Info size={19} />}
      <div>
        <small className="flag">{warn ? "확인 필요" : "안내"}</small>
        <p>{f.message}</p>
      </div>
    </div>
  );
}

function profileGaps(u: User | undefined) {
  if (!u) return [];
  const gaps: string[] = [];
  if (u.birthYear === null) gaps.push("출생연도");
  if (u.joinedOn === null) gaps.push("입사일");
  if (u.isSmeEmployee === null) gaps.push("중소기업 여부");
  return gaps;
}

/** 확인을 마친 명세서 상세 화면 아래에 붙는 점검 영역. */
export function CheckPanel({
  id,
  joinDate,
}: {
  id: number;
  joinDate: string | null;
}) {
  const me = useQuery({
    queryKey: meKey(),
    queryFn: () => api<User>("users/me"),
  });
  const findings = useQuery({
    queryKey: findingsKey(id),
    queryFn: () => api<Finding[]>("payslips/" + id + "/findings"),
  });
  const [status, setStatus] = useState<CheckResult["ruleStatus"] | null>(null);
  const run = useMutation({
    mutationFn: () => api<CheckResult>("payslips/" + id + "/check", "POST"),
    onSuccess: (r) => {
      setStatus(r.ruleStatus);
      void cache.invalidateQueries({ queryKey: findingsKey(id) });
      void cache.invalidateQueries({ queryKey: tasksKey() });
    },
  });
  const fillJoin = useMutation({
    mutationFn: (u: User) =>
      api<User>("users/me/profile", "PUT", {
        birthYear: u.birthYear,
        joinedOn: joinDate,
        isSmeEmployee: u.isSmeEmployee,
        militaryServiceMonths: u.militaryServiceMonths,
      }),
    onSuccess: (u) => cache.setQueryData(meKey(), u),
  });
  const gaps = profileGaps(me.data);
  const list = findings.data ? latest(findings.data) : [];
  const checked = list.length > 0;

  return (
    <section className="card">
      <div className="section-head">
        <SearchCheck />
        <h2>놓친 감면·공제 점검</h2>
        <button
          className="primary push"
          disabled={run.isPending}
          onClick={() => run.mutate()}
        >
          {run.isPending ? "점검 중" : checked ? "다시 점검" : "점검하기"}
        </button>
      </div>
      {gaps.length > 0 && (
        <div className="notice">
          <UserRound size={18} />
          <span>
            {gaps.join("·")}을 입력하면 중소기업 취업자 소득세 감면까지 점검할
            수 있어요. <Link to="/me">내 정보 입력</Link>
          </span>
        </div>
      )}
      {me.data && me.data.joinedOn === null && joinDate && (
        <div className="notice">
          <CalendarClock size={18} />
          <span>
            명세서에 입사일 {day(joinDate)}이 적혀 있어요. 맞으면 내 정보에
            넣을게요.{" "}
            <button
              className="text-btn"
              disabled={fillJoin.isPending}
              onClick={() => fillJoin.mutate(me.data!)}
            >
              입사일로 저장
            </button>
          </span>
        </div>
      )}
      <Problem error={run.error || findings.error || fillJoin.error} />
      {findings.isPending ? (
        <Loading />
      ) : checked ? (
        <>
          {list.map((f) => (
            <FindingRow f={f} key={f.id} />
          ))}
          <p className="fineprint">
            공개된 기준으로 계산한 예상치 안내예요 (규칙 {list[0].ruleVersion}
            {status === "VERIFIED" ? "" : ", 법령 원문 검증 전"}). 최종 확인은
            회사 급여 담당자·국세청에서 해 주세요.
          </p>
          <Link className="secondary" to="/tasks">
            <ListChecks size={16} /> 확인할 일 보기
          </Link>
        </>
      ) : run.isSuccess ? (
        <p>이번 점검에서 확인할 내용이 없어요.</p>
      ) : (
        !run.isPending && (
          <p>
            확인한 금액으로 4대보험·지방소득세 공제, 중소기업 취업자 감면, 중도
            입사 연말정산을 점검해요.
          </p>
        )
      )}
    </section>
  );
}

export function Profile() {
  const me = useQuery({
    queryKey: meKey(),
    queryFn: () => api<User>("users/me"),
  });
  if (me.isPending) return <Loading />;
  if (me.error || !me.data)
    return <Problem error={me.error} retry={me.refetch} />;
  return <ProfileForm u={me.data} />;
}

function ProfileForm({ u }: { u: User }) {
  const [birthYear, setBirthYear] = useState(u.birthYear?.toString() ?? "");
  const [joinedOn, setJoinedOn] = useState(u.joinedOn ?? "");
  const [sme, setSme] = useState(
    u.isSmeEmployee === null ? "" : String(u.isSmeEmployee),
  );
  const [military, setMilitary] = useState(
    u.militaryServiceMonths?.toString() ?? "",
  );
  const [saved, setSaved] = useState(false);
  const save = useMutation({
    mutationFn: () =>
      api<User>("users/me/profile", "PUT", {
        birthYear: birthYear ? Number(birthYear) : null,
        joinedOn: joinedOn || null,
        isSmeEmployee: sme === "" ? null : sme === "true",
        militaryServiceMonths: military ? Number(military) : null,
      }),
    onSuccess: (updated) => {
      cache.setQueryData(meKey(), updated);
      setSaved(true);
    },
  });
  return (
    <>
      <Hero
        title="내 정보"
        subtitle="감면 대상인지 점검할 때만 써요. 모르는 칸은 비워 두세요."
      />
      <form
        className="card profile"
        onSubmit={(e) => {
          e.preventDefault();
          setSaved(false);
          save.mutate();
        }}
      >
        <label>
          출생연도
          <input
            inputMode="numeric"
            placeholder="예: 2000"
            value={birthYear}
            onChange={(e) => setBirthYear(e.target.value.replace(/\D/g, ""))}
          />
        </label>
        <label>
          입사일 (근로계약일)
          <input
            type="date"
            value={joinedOn}
            onChange={(e) => setJoinedOn(e.target.value)}
          />
        </label>
        <label>
          지금 회사가 중소기업인가요?
          <select value={sme} onChange={(e) => setSme(e.target.value)}>
            <option value="">모름</option>
            <option value="true">예</option>
            <option value="false">아니오</option>
          </select>
        </label>
        <label>
          병역 이행 기간 (개월)
          <input
            inputMode="numeric"
            placeholder="없으면 비워 두세요"
            value={military}
            onChange={(e) => setMilitary(e.target.value.replace(/\D/g, ""))}
          />
          <small>청년 나이(만 34세 이하)를 계산할 때 최대 6년까지 빼요.</small>
        </label>
        <Problem error={save.error} />
        {saved && <p className="ok">저장했어요. 명세서에서 다시 점검해 보세요.</p>}
        <button className="primary" disabled={save.isPending}>
          {save.isPending ? "저장 중" : "저장"}
        </button>
      </form>
    </>
  );
}

export function Tasks() {
  const tasks = useQuery({
    queryKey: tasksKey(),
    queryFn: () => api<Task[]>("tasks"),
  });
  const update = useMutation({
    mutationFn: ({ id, status }: { id: number; status: Task["status"] }) =>
      api<Task>("tasks/" + id + "/status", "PATCH", { status }),
    onSuccess: () => cache.invalidateQueries({ queryKey: tasksKey() }),
  });
  const open = tasks.data?.filter((t) => t.status === "TODO") ?? [];
  const closed = tasks.data?.filter((t) => t.status !== "TODO") ?? [];
  return (
    <>
      <Hero
        title="확인할 일"
        subtitle="점검에서 나온 일을 기한 순서로 모았어요."
      />
      <section className="card">
        <div className="section-head">
          <ListChecks />
          <h2>남은 일</h2>
          {tasks.data && <b className="pill">{open.length}개</b>}
        </div>
        <Problem error={tasks.error || update.error} retry={tasks.refetch} />
        {tasks.isPending ? (
          <Loading />
        ) : open.length ? (
          open.map((t) => (
            <div className={"task " + (t.overdue ? "warn" : "")} key={t.id}>
              <strong>{t.title}</strong>
              {t.description && <p>{t.description}</p>}
              <small>
                <CalendarClock size={14} />{" "}
                {t.dueOn
                  ? day(t.dueOn) + (t.overdue ? " · 기한 지남" : "까지")
                  : "기한 없음 (회사 연말정산 일정 확인)"}
              </small>
              <div className="actions">
                <button
                  className="primary"
                  disabled={update.isPending}
                  onClick={() => update.mutate({ id: t.id, status: "DONE" })}
                >
                  완료
                </button>
                <button
                  className="secondary"
                  disabled={update.isPending}
                  onClick={() =>
                    update.mutate({ id: t.id, status: "NOT_APPLICABLE" })
                  }
                >
                  해당 없음
                </button>
              </div>
            </div>
          ))
        ) : (
          <p>남은 일이 없어요. 명세서를 점검하면 여기에 생겨요.</p>
        )}
      </section>
      {closed.length > 0 && (
        <section className="card">
          <h2>끝낸 일</h2>
          {closed.map((t) => (
            <div className="line" key={t.id}>
              <span>{t.title}</span>
              <span>
                {t.status === "DONE" ? "완료" : "해당 없음"}{" "}
                <button
                  className="text-btn"
                  onClick={() => update.mutate({ id: t.id, status: "TODO" })}
                >
                  되돌리기
                </button>
              </span>
            </div>
          ))}
        </section>
      )}
    </>
  );
}
