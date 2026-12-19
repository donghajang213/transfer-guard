# transfer-guard

간편 송금 API 하나를 두고, **MR 한 건이 배포되기까지 통과해야 하는 보안 관문**을 직접 세운 DevSecOps 실습 저장소입니다.
앱은 작게 두고 파이프라인과 관문이 주인공입니다. 각 관문은 "통과하는 경우"뿐 아니라 **"막아야 하는 경우를 실제로 막았는지"**까지 확인했습니다.

- 기간: 2026-12-08 ~ 2026-12-20 (시즌 3, 14일차)
- 환경: WSL2 Ubuntu 위 로컬 실습실 (Docker, kind). 외부 시스템은 스캔하지 않았습니다
- 과정 기록: 블로그 [hahack.tistory.com](https://hahack.tistory.com) `[시즌 3] DevSecOps로 취업하기`

## 전체 흐름

```mermaid
flowchart LR
  mr["MR"] --> ci["GitLab CI: Gitleaks, 테스트, SonarQube, Semgrep, Trivy SCA, 이미지 빌드·스캔"]
  ci -->|머지| main["main"]
  main -->|webhook| jenkins["Jenkins (kind 파드): Buildah 빌드, Trivy, Harbor push, cosign 서명"]
  jenkins --> harbor[("Harbor: 자동 스캔, 태그 불변")]
  main -->|values.yaml의 digest| argo["Argo CD"]
  argo --> k8s["kind 클러스터"]
  harbor --> k8s
  kyverno["Kyverno: 서명, non-root, 리소스, 권한"] -.->|입구 검사| k8s
  vault["Vault"] -.->|DB 비밀번호| k8s
  zap["ZAP baseline + 만료 예외"] -.->|점검| k8s
  kcheck["kcheck (Go)"] -.->|운영 점검| k8s
```

| 역할 | 도구 |
|---|---|
| 검증 (MR) | GitLab CI + GitLab Runner |
| 릴리스 빌드 (main) | Jenkins, kind 위 일회용 파드 에이전트, rootless Buildah |
| 레지스트리 | Harbor (사설 CA, 자동 스캔, High 이상 실행 방지, 태그 불변) |
| 배포 | Helm + Argo CD (GitOps, selfHeal) |
| 입구 정책 | cosign 서명 + Kyverno (ImageValidatingPolicy, ValidatingPolicy CEL) |
| 비밀 관리 | Vault (Kubernetes auth, Agent Injector) |

## 관문과 막은 증거

| 관문 | 도구 | 실제로 막은 것 |
|---|---|---|
| 비밀 정보 | Gitleaks + 커스텀 규칙 | 가짜 GitHub 토큰이 든 MR 차단. 기본 규칙이 못 잡은 실습용 비밀번호 4건을 커스텀 규칙이 탐지 |
| 코드 품질 | SonarQube Quality Gate | 문자열 연결 SQL을 넣은 MR 차단 |
| 코드 규칙 | Semgrep 커스텀 규칙 | 계좌번호 평문 로그 2건 차단 (SonarQube는 Accept하면 통과해서 Semgrep이 강제) |
| 의존성 | Trivy SCA + CycloneDX SBOM | log4j-core 2.14.1 (CRITICAL 2, HIGH 1) 차단. Go 간접 의존성 golang.org/x/net HIGH 2건 차단 → 버전 올림 |
| 이미지 | Trivy image + Harbor | 베이스 이미지 glibc HIGH 차단 → 패치 후 통과. CI를 거치지 않은 이미지는 Harbor가 pull 거부 |
| 태그 | Harbor 태그 불변 | 같은 태그 재push 거부 |
| 서명 | cosign + Kyverno | 서명 없는 이미지로 바꾸는 `kubectl set image`를 Deployment 단계에서 거부 |
| 파드 설정 | Kyverno 커스텀 정책 | root 실행, latest 태그, 리소스 제한 누락, privileged, 빌드 파드의 추가 capability 거부 |
| 설정 드리프트 | Argo CD selfHeal | git에 없는 이미지로 바꾼 것을 30초 안에 되돌림 |
| 비밀 주입 | Vault | DB 비밀번호가 git·CI 변수·쿠버네티스 Secret 어디에도 없음. 다른 ServiceAccount는 403 |
| 동적 점검 | OWASP ZAP baseline | 경고는 실패로. 예외는 사유·담당자·만료일 필수, 90일 초과 거부, 만료되면 다시 실패 |
| 운영 점검 | kcheck (Go, client-go) | 이미 떠 있는 파드의 privileged·root·hostPath·리소스 누락 검출 (Kyverno 예외 네임스페이스에서 43건) |

## 직접 만든 규칙과 도구

| 경로 | 내용 |
|---|---|
| `.gitleaks.toml` | 평문 비밀번호 대입, Java 비밀번호 리터럴, 내부 토큰 형식(`tg_live_`, `tg_test_`) 규칙 |
| `.semgrep/transfer-guard.yml` | 문자열 연결 SQL(CWE-89), 계좌번호 평문 로그(CWE-532) |
| `tools/osv_compare.py` | SBOM을 OSV API에 직접 조회해 Trivy 결과와 비교 |
| `policies/` | Kyverno 정책 3개와 시험 매니페스트 |
| `tools/zap_gate_conf.py`, `security/` | ZAP 규칙을 관문으로 바꾸고 만료일 있는 예외를 적용 |
| `tools/kcheck/` | 파드 설정 점검 CLI (매니페스트 파일, 클러스터 모두) |

## 최소 권한으로 한 일

- 이미지 빌드에 docker.sock과 privileged를 쓰지 않음 (GitLab CI는 rootless BuildKit, Jenkins는 rootless Buildah)
- Buildah 예외는 SETUID·SETGID만. 하나씩 빼 보는 시험으로 SETFCAP이 필요 없음을 확인하고 제거
- Harbor robot을 용도별로 분리 (push, 서명 확인, pull), 모두 90일 만료
- 앱은 uid 10001, 읽기 전용 루트 파일시스템, 이미지 digest 고정

## 저장소 구조

```text
src/                      송금 API (Spring Boot)
.gitlab-ci.yml            검증 파이프라인
Jenkinsfile, ci/          릴리스 빌드, 빌드 파드, cosign 공개키
Dockerfile
policies/                 Kyverno 정책과 시험 파일
deploy/helm/              Helm 차트 (앱 + PostgreSQL + Vault 주석)
deploy/argocd/            Argo CD Application
security/                 ZAP 기준과 예외
tools/                    직접 만든 도구
```

## 알려진 한계

실습실이라 의도적으로 남긴 약점입니다. 다음 시즌 과제로 둡니다.

- 클러스터 안 통신에 TLS 없음 (ZAP 예외 10105, 만료 2027-01-31)
- cosign 투명성 로그 없음, 서명 키는 Jenkins 자격 증명에 보관
- Vault 잠금 해제 키 1개, 재부팅 후 수동 unseal
- 새 이미지가 서명되면 `values.yaml`의 digest를 사람이 MR로 바꿈
- GitLab CI Runner 하나는 아직 docker.sock 사용

## 앱 API

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/accounts` | 내 계좌 목록 (계좌번호 마스킹) |
| GET | `/api/accounts/{id}` | 내 계좌 조회 |
| POST | `/api/transfers` | 송금 (잔액·1회·1일 한도, `Idempotency-Key`로 이중 송금 방지) |
| GET | `/api/accounts/{id}/transactions` | 거래 내역 |

실습용 계정 `alice` / `alice-local-pw`, `bob` / `bob-local-pw`는 공개를 전제로 만든 값입니다.
