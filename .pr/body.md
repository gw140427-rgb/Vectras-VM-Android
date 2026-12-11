## 요약

NeoVM에 요청한 **4가지 파워 기능 + 부팅 확장(UEFI/부트 순서/TPM) + 가상 CPU 모델 확장 + 번역 + 소리·디스크 버그 수정**을 담았습니다. `master`(`58f4acf`)에서 `feat/neovm-power-features` 브랜치로 작업했고, 머지는 하지 않았습니다.

빌드: **GitHub Actions `Build NeoVM Debug APK` 성공** — [run 48741854838](https://github.com/gw140427-rgb/Vectras-VM-Android/actions/runs/48741854838) (`8024dfa`, PR head), 아티팩트 `neovm-debug-apk`(41.2MB, artifact id 16498927438) [다운로드](https://api.github.com/repos/gw140427-rgb/Vectras-VM-Android/actions/artifacts/16498927438/zip)

## 1. ⚡ 빠른 스냅샷 (켜둔 상태 저장 · 즉시 부팅)

- `SnapshotManager` 신규: QMP로 `savevm` / `info snapshots` / `delvm` 실행, qcow2 매직(`QFI\xfb`) 검사
- `DataMainRoms.bootSnapshot` + `StartVM`의 `-loadvm`으로 **저장한 상태에서 바로 부팅**
- 디스크가 qcow2가 아니면(또는 hd1이 raw) 스냅샷을 막고 안내 문구만 표시 — 크래시 없음
- 진입: VM 길게 누르기 → `빠른 스냅샷`, 실행 중 컨트롤러 → `빠른 스냅샷`

## 2. 🚀 앱 자동 부팅 & 원클릭 SSH

- `AutoStartManager`: 한 대만 지정(단일 VM id 저장). 앱 프로세스당 **1회만** 시도하고, 이미 VM이 돌고 있으면 건너뜀
- VM 옵션의 `앱 시작 시 자동 부팅`으로 켜고 끔
- `SshManager`: `hostfwd=tcp:127.0.0.1:<port>-:22`를 자동 생성, **포트가 사용 중이면 다음 빈 포트로 이동**
- 실행 중 컨트롤러 → `SSH로 접속`: 명령(`ssh -p 2222 neovm@127.0.0.1`) 복사 또는 `ssh://` 인텐트로 터미널 앱 열기(앱 없으면 복사로 대체)

## 3. 🎛️ 원클릭 OS 프리셋 + 상한 확장

- `VmPresets`: 가벼운 리눅스(CLI) / 데스크톱 리눅스 / 윈도우 ARM64 / 윈도우 x86_64 + **이 기기에 맞춘 추천값**(전체 RAM의 60% 이내, 128MB 단위)
- VM 생성 화면 맨 위 `OS 프리셋` 한 줄에서 한 번에 CPU·RAM·디스플레이·네트워크·펌웨어 채움
- 코어 선택 8 → **16**(부팅 시 사용 가능한 스레드로 다시 제한), 메모리 목록 **최대 64GB**까지
- 가상 CPU 모델 대폭 추가
  - x86_64: `max`, `qemu64`, `Nehalem`, `Westmere`, `SandyBridge`, `IvyBridge`, `Haswell`, `Broadwell`, `Skylake-Client/Server`, `Cascadelake-Server`, `Cooperlake`, `Icelake-Client/Server`, `SapphireRapids`, `GraniteRapids`, `EPYC`, `EPYC-Rome`, `EPYC-Milan`, `EPYC-Genoa`, `Dhyana` 등
  - aarch64: `max`, `cortex-a35/a53/a55/a57/a72/a76`, `cortex-a78`, `cortex-a710`, `cortex-x1`, `neoverse-n1/n2/v1`
  - ※ QEMU가 모르는 모델을 고르면 `unable to find CPU model`로 종료되며, 4번 진단이 그 원인을 한 줄로 알려줍니다.

## 4. 🛠️ QEMU 꺼짐 원인 1줄 진단

- `QemuDiagnostics`: 로그를 패턴 분석해 한 줄 원인 + 해결 힌트 표시
  - 메모리 부족/OOM, 이미지·ISO 누락, 포트 충돌, 잘못된 QEMU 옵션, 권한, proot/QEMU 환경, 이미지 손상, 스냅샷 오류, TPM, 화면(X11/OpenGL), CPU 모델, 이미지 잠김, 저장 공간
- 적용 위치: VM 종료 다이얼로그(로그 위에 요약), 실행 중 컨트롤러 → `QEMU가 왜 꺼졌나요?`, 예외 발생 시

## 5. 부팅 확장 (UEFI · 부트 메뉴 · 부트 순서 · TPM)

- 펌웨어 설정을 체크박스 2개 → **선택 하나**로 정리: `레거시 BIOS` / `UEFI(OVMF)` / `사용자 지정(고급 파라미터)`
  - ARM64는 `QEMU_EFI` 고정이라 UEFI/사용자 지정만 노출
- 부트 순서에 **디스크 우선(c→d)**, **ISO(CD-ROM) 우선(d→c)** 추가 + `부트 메뉴` 토글 유지
- **TPM 2.0: 이 빌드에는 `swtpm` 바이너리가 없습니다.** `assets/bootstrap/*.tar`(proot·termux-x11만 포함), `assets/firmware`, `download-qemu.sh` 어디에도 swtpm/libtpms가 없어서
  - 그래서 UI에서 TPM 토글을 **비활성 + "이 빌드에는 swtpm 바이너리가 없어 TPM을 켤 수 없어요"** 안내로 두고, QEMU 인자도 만들지 않습니다(가짜 명령 없음)
  - `TpmManager`에 연동 구조는 준비돼 있습니다: `distro/usr/bin/swtpm` 등이 생기면 자동으로 감지 → swtpm 데몬 기동 → `-chardev socket... -tpmdev emulator -device tpm-tis`(ARM64는 `tpm-tis-device`) 연결, VM 종료 시 pkill로 정리

## 6. 번역

- 신규 문자열 **64개**를 `values`(영어), `values-ko`, `values-ar`, `values-pt-rBR`, `values-pt-rPT`, `values-ru`, `values-vi`, `values-zh-rCN`에 모두 추가 (기본값은 항상 `values/`에 존재 → 리소스 누락 경고 없음)
- `values-ko`에서 영어로 남아 있던 UI 문자열 **115개**를 한국어로 보충 (알림, 환경 설정, 생성 화면 안내 등)
- CPU·네트워크·사운드·그래픽 **모델 이름은 고유명사라 그대로** 두었고, Termux:X11(liblorie) 내부 설정 일부는 이번 범위에서 제외했습니다.

## 7. 소리·디스크 버그 수정

소리
- `StreamAudio.stop()`: 초기화 전/이미 중지된 `AudioTrack`에서 `stop()`이 `IllegalStateException`으로 크래시 → 상태 확인 + release, 재생 스레드의 모든 종료 경로에서 정리
- `StreamAudio.play/applyEffect`: context·파일 경로 null 가드, Equalizer 없는 기기/해제된 이퀄라이저 NPE 가드, `AudioTrack` 생성·재생 실패 시 조용히 중지
- `PulseAudio`: `stop()` 후 다시 `start()`하면 `RejectedExecutionException` → 실행기 재생성, UI 스레드에서 `waitFor()`로 멈추던 것을 제거, 리더 스트림 close
- `VmAudioManager`: context/오디오 파일 null 가드

디스크
- `ExportRomActivity`: `Uri.parse(...).getPath()`가 null인 값에서 NPE → 안전한 파일명 추출기, **새 설정(tpm/bootSnapshot/ssh)도 함께 내보내기**
- `CreateImageDialogFragment`: 이름·용량 검증(경로 문자·1~2048GB), `mkdirs()` 실패 처리, 백그라운드에서 `requireContext()/requireActivity()` 호출하던 분리-크래시 제거, 성공 판정을 파일 존재+에러 문자열로
- `StorageConfigsDialog`: 시트가 닫힌 뒤 백그라운드 스레드에서 `requireContext()` 호출 → context를 미리 확보
- `FileUtils.isFileExists(null)` NPE → false 반환 (거의 모든 화면이 쓰는 함수)

## 검증

- ✅ `Build NeoVM Debug APK` (Actions) **success** — `:app:processDebugResources` + `:app:compileDebugJavaWithJavac` 포함 전체 `assembleDebug` 통과, APK 아티팩트 생성
- ✅ 모든 `strings.xml`/레이아웃 XML 파싱 검사, 로케일별 중복 키 0, `R.string` 참조 누락 0, 새 레이아웃 id ↔ 바인딩 일치 확인
- ⚠️ **로컬 `:app:compileDebugJavaWithJavac`은 실행하지 못했습니다** — 이 작업 환경에 JDK/Android SDK가 없어서, 동일한 Gradle 태스크를 GitHub Actions에서 통과시키는 것으로 대체했습니다.
- ⚠️ **실기 검증 없음**: 스냅샷 저장/복원, SSH 접속, 자동 부팅, 프리셋 적용, 소리/디스크 수정은 실제 기기(A16)에서 돌려보지 못했습니다. APK를 설치해 확인이 필요합니다.
