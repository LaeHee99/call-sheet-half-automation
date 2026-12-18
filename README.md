# Half Auto Call Sheet

1차 상담에서 파악한 항목을 버튼으로 선택하고, 희망 조건과 고려 사항을 입력해
`2. 고관여후보자 명부`의 준비된 빈 행에 등록합니다. 등록 후 정정은 기존 명부에서 합니다.

## IntelliJ에서 실행

Java 17을 사용합니다. 저장소의 `build.gradle`이 있는 폴더를 IntelliJ에서 열고
Gradle JVM을 Java 17로 설정하세요. `HalfAutoCallSheetApplication`의 main을
실행하거나 Git Bash·macOS 터미널에서 아래 명령을 실행하세요.

```bash
./gradlew test
./gradlew bootRun
```

브라우저에서 `http://127.0.0.1:8080`을 엽니다. 초기값은 **연습 모드**입니다.
가상 ID `01234567`로 선택 버튼과 등록을 시험할 수 있습니다. 연습 결과는 프로그램을
종료하면 사라집니다. 화면은 `GET /api/candidates/options`로 선택지를 받고,
`POST /api/candidates`로 한 번에 등록합니다.

## 후보자 콜의 통화 기록 복사

화면의 **통화 기록 복사**로 기대 수익부터 특이사항까지 정해진 10개 항목을 복사할 수
있습니다. 기대 수익은 선택한 희망 월수입을 사용합니다. 참여의사는 활동 시작 시점의 선택값을
그대로 사용합니다. GA 매칭은 세부 시점을 입력하면 그 값을 우선합니다. 입력하지 않은 항목은
“확인 필요”로 표시합니다. 특이사항은 고려 사항이 없으면 비워 둡니다.

세부 입력은 복사용 문구에만 적용됩니다. 명부에 등록한 뒤에도 방금 만든 통화 기록이
남으므로 후보자 콜의 기록란에 붙여 넣을 수 있습니다. 새 후보자 입력을 시작하면
복사 영역은 새 입력 내용으로 바뀝니다.

## 브라우저 로그인 없이 테스트용 구글 시트 연결

Google Sheets API가 활성화된 프로젝트에 서비스 계정을 만듭니다. 테스트 시트의 공유
설정에서 서비스 계정 이메일에 편집자 권한을 부여합니다. 발급한 JSON 키는 저장소와
실행파일 밖에 두고, 사용자 홈의 .half-auto-call-sheet/settings.yaml에 지정합니다.

~~~yaml
intake:
  mode: google
  google:
    first-registration-row: 6
    last-registration-row: 100
    spreadsheet-id: "<테스트 스프레드시트 ID>"
    service-account-key-file: "C:/path/outside/repo/service-account.json"
~~~

키 파일 경로는 INTAKE_GOOGLE_SERVICE_ACCOUNT_KEY_FILE 환경 변수로도 설정할 수 있습니다.
앱을 실행한 뒤 **시트 연결 확인**을 누르고 가상 후보자 한 건을 등록합니다.
키 경로를 설정하면 브라우저 OAuth 대신 서비스 계정을 사용합니다.

first-registration-row와 last-registration-row에는 처음 준비한 등록 범위의 시작과 끝을
지정합니다. 설정한 마지막 행은 자동 보충에 쓸 템플릿입니다. 해당 행에 B·C 수식과
D·E·F·N·V 드롭다운이 있어야 합니다. 처음 한 번 설정하면, 등록 범위가 다 찼을 때 앱이
끝에 최대 20행을 자동으로 마련합니다. 기존 시트의 끝에서는 행을 덧붙입니다.
수식이 있는 자동 채움 칸, 셀 서식, 드롭다운을 복제합니다.
보충된 범위는 시트에 HALF_CALL_REGISTRATION_END 이름으로 기록되므로 앱을
다시 시작해도 이어서 사용합니다. 보충할 때마다 설정 파일을 바꿀 필요는 없습니다.
환경 변수 INTAKE_GOOGLE_FIRST_REGISTRATION_ROW와 INTAKE_GOOGLE_LAST_REGISTRATION_ROW도 지원합니다.

## 브라우저 OAuth로 테스트용 구글 시트 연결

1. 회사에서 사용을 허용한 Google Cloud 프로젝트에 Google Sheets API를 활성화하고,
   OAuth 클라이언트 유형 **데스크톱 앱**을 만듭니다.
2. 개인 홈 폴더에 `.half-auto-call-sheet/settings.yaml`을 만듭니다.
   Windows와 macOS 모두 사용자 홈을 기준으로 읽습니다.

3. 가상 데이터가 들어 있는 테스트 시트와 OAuth 정보를 아래 형식으로 설정합니다.
   `owners`는 입력란에 표시할 추천 이름입니다. 쉼표로 구분하며 생략할 수 있습니다.
4. 프로그램을 다시 실행한 뒤 **구글 계정 연결**을 눌러 편집 권한이 있는 회사 계정으로
   로그인합니다. 최초 연결은 브라우저에서 하며, 프로그램 재시작 후 다시 연결합니다.
5. **시트 연결 확인**을 누르면 지정한 탭의 5행 머리글을 읽고 예상 열과 비교합니다.
   후보자 행을 읽거나 쓰지 않습니다. 쓰기 권한과 자동 채움 동작은 테스트용 시트에
   가상 후보자 한 건을 등록해서 확인합니다.

```yaml
intake:
  mode: google
  owners: "가상 담당자 A,가상 담당자 B"
  google:
    first-registration-row: 6
    last-registration-row: 100
    spreadsheet-id: "<승인된 테스트 스프레드시트 ID>"
    client-id: "<데스크톱 OAuth 클라이언트 ID>"
    client-secret: "<발급받은 경우 설정>"
```

인증 설정을 실행파일이나 저장소에 넣지 않습니다. 시트 ID 등은 환경변수
`INTAKE_GOOGLE_SPREADSHEET_ID`, `INTAKE_GOOGLE_CLIENT_ID`,
`INTAKE_GOOGLE_CLIENT_SECRET`으로도 설정할 수 있습니다.
운영 모드는 `INTAKE_MODE=google`, 담당자 목록은 `INTAKE_OWNERS`를 사용합니다.
OAuth 요청과 시트 API는 공식 문서를 따릅니다.
[Google 데스크톱 앱 OAuth](https://developers.google.com/identity/protocols/oauth2/native-app)
· [Google Sheets 셀 값 갱신](https://developers.google.com/workspace/sheets/api/reference/rest/v4/spreadsheets/request#UpdateCellsRequest)

- 기존 A열 전체에서 중복 ID를 찾습니다. 지정한 등록 범위에서 A열과 직접 입력 열이
  모두 빈 첫 행의 지정 셀에만 값을 씁니다. 등록 범위가 다 차면 새 행은 그 범위 바로 뒤에 추가됩니다.
- E열은 `매칭 대기`, F열은 `GA 탐색`으로 채웁니다.
- 새 명부에서 콜 담당자는 D열, 본업 여부 H열, 현직 설계사 J열, 보험 경력 K열,
  자격증 L열, 활동 시작 시점 N열, 활동 가능 시간 O열, 희망 월수입 P열,
  희망 조건 Q열, 고려 사항 R열, 연락 가능 시간 S열, 미팅 가능 시간 T열,
  이동 가능 지역 U열, 정보 전달 동의 V열에 기록합니다. 통화 기록에서는 희망 조건을 조건에, 고려 사항을 특이사항에 표시합니다.
  후보자 ID와 콜 담당자, 정보 전달 동의(Y/N)는 필수입니다. N열은 드롭다운을
  사용하며, 선택한 값이 있을 때 그 행의 기존 수식을 갱신합니다.
  입력한 콜 담당자는 같은 브라우저에서 프로그램을 종료할 때까지 유지됩니다.
- B·C·G·I·M열은 기존 자동 채움을 유지합니다. 실제 명부를 연결하기 전에
  **테스트 사본에서 A열 입력 후 B·C 자동 채움이 작동하는지** 확인합니다.
  Apps Script의 단순 `onEdit` 트리거는 API 요청으로 실행되지 않습니다.
  [Google 트리거 안내](https://developers.google.com/apps-script/guides/triggers#restrictions)
- 한 번에 한 PC에서 등록하는 운영을 기준으로 작성했습니다. 나중에 인톡 케어
  홈페이지에서 여러 명이 동시에 쓰면 등록 API 쪽에서 중복 확인과 쓰기를 통합합니다.

## Windows와 macOS 실행파일 만들기

**빌드하는 PC**에는 JDK 17의 `jpackage`가 필요합니다. Windows에서는 Git Bash,
macOS에서는 터미널에서 실행합니다.

```bash
./scripts/package-desktop.sh portable
```

- Windows는 `dist/windows/app-image/HalfAutoCallSheet/` 폴더 전체를 복사하고
  `HalfAutoCallSheet.exe`를 엽니다.
- macOS는 `dist/macos/app-image/HalfAutoCallSheet.app`을 복사해 엽니다.
- 해당 OS에서 빌드한 패키지에는 Java 런타임이 들어 있습니다. 앱은 브라우저를 열며,
  작업이 끝나면 화면 상단의 **프로그램 종료**를 사용합니다.
- 설치 패키지가 필요하면 `./scripts/package-desktop.sh installer`를 실행합니다.
  결과는 Windows에서 설치 `.exe`, macOS에서 `.dmg`입니다.
  Windows 설치 파일을 만드는 개발 PC에는 JDK가 요구하는 WiX가 필요합니다.
  [JDK 17 패키징 안내](https://docs.oracle.com/en/java/javase/17/jpackage/packaging-overview.html)
