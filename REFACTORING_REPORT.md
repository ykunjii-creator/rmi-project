# Java RMI 학사지원 시스템 개선 보고서

## 기준 소스와 작업 범위

작업 시작 시 `/workspace`에 프로젝트 체크아웃이나 로컬 변경 사항이 없었다. GitHub의 `main` 브랜치 커밋 `23c23466fbce61f15c71ccce91a5fe1e23e15db4`에서 파일을 읽어 `/workspace/rmi-project`에 작업 사본을 만들었다. 셸에서 GitHub로 직접 연결할 수 없어 GitHub 커넥터로 기준 소스를 받았다. 작업 사본에는 Git 메타데이터가 없어 `git status` 대신 기준 사본과 경로별 비교를 사용했다. 원격 저장소에 커밋하거나 푸시하지 않았다. Pipe & Filter, Event-Bus, 기존 발표 자료는 작업 범위에서 제외했다. [기준 커밋](https://github.com/ykunjii-creator/rmi-project/commit/23c23466fbce61f15c71ccce91a5fe1e23e15db4)

기존 프로젝트는 Eclipse의 `Client`, `Server`, `Data` 세 프로젝트로 구성된다. 각 프로젝트의 `src`는 자체 클래스 경로로 컴파일한다. RMI Registry에 `Data`와 `Server`를 등록하고 Client는 `Server`를 조회한다. 기존 코드에 콘솔 조회·신청·취소, 이미 이수한 과목 및 중복 신청 거절, 같은 요일의 시간 충돌 검사, 명령 로그, 학생 이수 및 과목 선수과목 데이터가 있었다. 기존 과목 데이터와 코드에는 정원 항목이나 정원 검사가 없었다.

## 교수님 피드백 반영

| 항목 | 수정 전 | 수정 후 | 결과 |
| --- | --- | --- | --- |
| 로그인과 인증 상태 | Data의 평문 비교 결과를 Server가 `boolean`으로 전달. Client가 메뉴 진입을 판단하고 후속 호출은 인증 없이 처리 | Server가 검증 결과를 바탕으로 32바이트 난수 토큰 발급. 사용자 ID, 역할, 만료 시각을 Server에 보관. 로그아웃 시 토큰 폐기 | 해결 |
| 사용자·관리자 권한 | Client가 넘긴 학번으로 조회·신청·취소. 명령 로그에도 Client가 보낸 ID 사용 | Server가 세션에서 실제 학생 ID를 읽고 다른 학번 요청을 거절. 관리자만 전체 학생, 과목별 신청자, 학생·과목 관리 기능 사용. 명령 로그는 Server가 실제 요청자의 ID로 기록 | 해결 |
| Data 직접 접근 | Registry에서 Data를 조회하면 업무 메서드를 바로 호출 가능 | 모든 Data 메서드에서 Data와 Server가 공유하는 별도의 무작위 키 검증 | 해결 |
| 최초 접근 | 기존 계정의 비밀번호를 알아야 로그인 가능 | 첫 화면에서 학생이 가입 가능(학적이 없으면 학적과 계정을 함께 등록). 기존 계정은 오프라인에서 비밀번호 초기화 가능 | 해결 |
| 비밀번호 | `Accounts.txt`에 평문 저장 및 문자열 비교 | 기존 3개 계정을 PBKDF2-HMAC-SHA256으로 전환. 600,000회 반복, 계정별 16바이트 salt, 32바이트 해시, `MessageDigest.isEqual`로 해시 비교 | 해결 |
| 신청·취소 영속성 | 메모리의 Map으로만 관리 | `Registrations.txt`에 저장하고 시작 시 복원. 한 Data 프로세스에서 검사·저장을 직렬화하고 원자적으로 파일을 교체한 뒤 메모리 반영 | 해결 |
| 학생·과목 관리 | 조회만 가능 | 관리자 메뉴 8–11 추가. 기존 TXT에 저장하고 중복 ID, 잘못된 형식 및 참조, 없는 ID 처리 | 해결 |
| 선수과목 | 기존 필드와 표시만 있고 신청 시 미검사 | 학생의 기존 이수 목록에 모든 선수과목이 있을 때만 신청 허용. 미이수 과목 ID 표시 | 해결 |

## 책임과 요청 흐름

- **Client**는 콘솔 입력과 결과 출력, 현재 토큰 보관을 맡는다. 메뉴 표시에는 Server가 알려 준 관리자 여부를 사용한다. 일반 학생의 학번 입력은 로그인 ID로 대체된다.
- **Server**는 인증 성공 여부에 따라 세션을 발급하고 세션과 권한을 검사한다. 자기 학번 검사나 관리자 확인을 통과한 호출을 Data에 전달한다. Data 호출에 사용하는 키와 Client 토큰은 별개다.
- **Data**는 계정 검증, 학생·과목·이수·신청 데이터 조회와 저장을 맡는다. 신청의 중복, 선수과목, 시간 충돌 및 파일 저장을 하나의 잠금 안에서 검사하고 처리한다. 검사를 분리 호출하면 두 요청이 동시에 검사를 통과할 수 있으므로 기존 Data의 신청 검사를 같은 위치에서 확장했다.

```text
수정 전 로그인
Client → Server.authenticate(ID, 비밀번호) → Data.authenticate → 평문 비교
Data → Server → Client에 boolean 전달 → Client가 메뉴 표시

수정 후 로그인
Client → Server.login(ID, 비밀번호) → Data.authenticate(서버 키, ID, 비밀번호)
Data 키 검증 → PBKDF2 해시 검증 → 역할 또는 실패 반환
Server가 성공 시 세션 저장 → 불투명 토큰 반환 (실패 시 null)
Client → 보호된 호출에 토큰 첨부 → 종료 시 Server.logout(토큰) → 세션 삭제

수정 전 수강신청
Client → Server.registerCourse(입력 학번, 과목 ID) → Data
Data → 학생·과목 존재, 이미 이수, 중복, 시간 충돌 검사 → 메모리 갱신

수정 후 수강신청
Client → Server.registerCourse(토큰, 학번, 과목 ID)
Server → 토큰·만료·권한 검사 → 학생은 세션 학번으로 확정, 관리자는 지정 학번 사용
Server → Data.registerCourse(서버 키, 확정 학번, 과목 ID)
Data → 서버 키 검증 → 잠금 안에서 기존 검사와 실제 이수 목록 기반 선수과목 검사
Data → 임시 TXT 기록 → 원자적 교체 → 메모리 갱신 → 결과 반환
```

## 데이터 파일과 운영 정책

| 파일 | 한 줄 형식 |
| --- | --- |
| `Data/data/Students.txt` | `학번 이름 성 학과 [이수과목ID ...]`. 이름은 기존 파서에 맞춰 두 단어를 사용한다. 예시 `20100123 Hwang Myunghan CS 12345 23456 17651 17652` |
| `Data/data/Courses.txt` | `과목ID 교수 과목명 요일 시작시 끝시 [선수과목ID ...]`. 과목명은 한 단어 또는 밑줄로 연결한다. 예시 `17654 Ahn Analysis_of_Software_Artifacts WED 10 12 17651` |
| `Data/data/Registrations.txt` | `학번 과목ID`. 파일이 없으면 신청 내역 없이 시작한다. 첫 신청이 성공하면 파일이 생긴다. 존재하지 않는 학생·과목 또는 중복이 기록된 파일은 시작 시 오류로 알린다. |
| `Data/data/Accounts.txt` | `ID STUDENT또는ADMIN saltBase64 hashBase64`. PBKDF2 매개변수는 코드에 고정한다. |
| `Server/logs/SystemLog.txt` | `요청자ID \| 명령 \| 시각`. 인증·인가를 통과한 명령의 시도 시점에 기록한다. |

학생은 본인의 이수·신청 내역을 확인하고 신청·취소할 수 있다. 관리자는 조회 및 관리를 위해 학생 학번을 지정할 수 있다. 학생 추가는 학적 레코드를 만들고, 학생은 자신의 학번으로 Client에서 가입한다. 신청 또는 로그인 계정이 연결된 학생은 삭제를 거절한다. 과목에는 신청·이수·선수과목 참조가 하나라도 있으면 삭제를 거절한다. 이 정책은 신청이나 학사 이력을 함께 지우는 부작용을 방지한다.

Data는 데이터 디렉터리의 `.data.lock`에 잠금을 유지해 동시에 두 Data 프로세스가 같은 디렉터리를 갱신하지 못하게 한다. 파일 수정은 같은 디렉터리에서 임시 파일을 생성하고 디스크에 기록한 뒤 원자적으로 교체한다. 파일 쓰기나 교체가 실패하면 기존 메모리 상태를 유지하고 오류를 반환한다. 이 방식은 원자적 교체를 지원하는 파일시스템을 전제로 한다.

## Windows CMD 실행

JDK 21의 `bin`을 PATH에 등록한 뒤 압축을 푼 프로젝트 루트에서 실행한다. `C:\work\rmi-project`는 실제 경로로 바꾼다.

```bat
cd /d C:\work\rmi-project
compile.bat
run.bat
```

- `compile.bat`는 Data, Server, Client를 각각의 `bin`에 순서대로 컴파일한다. 컴파일 오류가 나면 해당 단계에서 종료한다.
- `run.bat`는 Windows 기본 PowerShell을 사용해 Registry의 루프백 1099 포트가 응답하는지 확인한다. 기존 `AccountList key`로 새 공유 키를 생성해 Data와 Server에만 전달한다. Data의 바인딩 완료 메시지와 Server의 Data 연결·바인딩 완료 메시지를 각각 확인한 뒤 다음 프로세스를 시작한다. Client는 실행한 CMD에서 바로 로그인할 수 있다.
- 준비 확인은 단계별로 최대 30초간 진행한다. 프로세스가 먼저 종료되거나 제한 시간을 넘기면 후속 실행을 중단하고 오류를 표시한다. Client에서 `X`를 선택하면 실행기가 시작한 Server, Data, Registry도 종료된다. 이미 1099 포트를 사용 중이라면 기존 Registry나 실행 중인 프로젝트를 먼저 종료한다.

### 처음 로그인하는 학생

1. `run.bat` 실행 후 첫 화면에서 `2. Register Student Account`를 선택한다.
2. 학번을 입력한다. 학적이 있는 학번(예: `20100124`)은 계정만 만들고, 학적이 없는 신규 학번은 이어서 이름·성·학과를 입력해 학적과 계정을 함께 등록한다.
3. 비밀번호를 12자 이상으로 설정하고 확인 입력란에 같은 값을 입력한다. 입력한 글자는 화면에 표시되지 않는다.
4. `Student account created.`가 표시되면 첫 화면에서 `1. Login`을 선택한다. 같은 학번과 방금 정한 비밀번호로 바로 로그인한다. `3. Exit`는 첫 화면에서 Client를 종료한다.

가입 요청은 `Client.registerStudentAccount → Server.registerStudentAccount → Data.registerStudentAccount` 순서로 전달된다. Server가 Data에 공유 키를 전달하고, Data는 학번 존재 여부·중복 여부·비밀번호 길이를 검사한다. `AccountList.savePassword`는 새 salt와 PBKDF2 해시를 만들어 `Accounts.txt`를 원자적으로 교체한 뒤 메모리 목록에 반영한다. 같은 학번에 동시 요청이 오면 한 건만 성공한다. 공개 가입 API에서 생성되는 역할은 항상 `STUDENT`다.

### 관리자 계정 최초 등록 및 기존 비밀번호 초기화

관리자 메뉴를 사용하려면 `compile.bat` 실행 후, `run.bat`을 실행하기 **전에** 최초 한 번 등록한다. 학생 학번과 겹치지 않는 관리자 ID를 고른다. 화면에 표시되지 않는 프롬프트에서 12자 이상의 비밀번호를 두 번 입력한다. `Account created.`가 나오면 등록이 완료된 것이다. 검증 드라이버를 사용할 때는 아래의 `testadmin`을 사용한다.

```bat
java -cp Data\bin AccountList add Data\data\Accounts.txt testadmin ADMIN
run.bat
```

기존 계정의 비밀번호를 모르면 운영자가 `run.bat`을 종료해 Data와 Server를 멈춘 뒤, 프로젝트 루트에서 아래 명령 하나를 실행한다. 초기화할 계정의 ID로 바꿔 입력한다. 기존 역할은 유지되고 새 salt와 해시가 저장된다. 초기화 후 `run.bat`을 실행하고 새 비밀번호로 로그인한다.

```bat
java -cp Data\bin AccountList reset Data\data\Accounts.txt 20100123
```

관리자 `testadmin`의 비밀번호를 잊었다면 같은 명령의 마지막 인자에 `testadmin`을 입력한다. `New password:`와 `Confirm password:`에 같은 값을 입력하고 `Password reset completed.`를 확인한다. Data 실행 중에는 오프라인 변경 명령이 잠금으로 거절된다. 기존 평문 계정 파일을 별도로 이전해야 하는 경우에만 Data를 종료한 상태에서 `java -cp Data\bin AccountList migrate Data\data\Accounts.txt`를 실행한다. 제공된 계정 3개는 이전이 적용되어 있다.

### 발표용 핵심 메서드

| 기존 코드에서 달라진 메서드 | 변경 이유 |
| --- | --- |
| `Server.authenticate` → `Server.login`, `requireSession`, `logout` | 로그인 성공 시 서버가 사용자·역할·만료 시각을 세션으로 관리한다. 후속 요청은 토큰으로 검사하고 종료 시 폐기한다. |
| `registerStudentAccount` (Client·Server·Data), `AccountList.savePassword` | 가입 확인은 Client에서 받고, 학번·중복·역할·저장은 Data에서 검증한다. 파일 저장 직후 같은 Data 프로세스에서 로그인할 수 있다. |
| `AccountList.authenticate` | 기존 평문 비교를 계정별 salt를 사용한 PBKDF2 해시 비교로 바꿨다. |
| `Server.registerCourse`, `cancelCourse`, 학생별 조회 메서드와 `studentId` | 일반 학생의 요청은 토큰에 연결된 학번으로 처리한다. Client가 다른 학번을 보내면 거절한다. |
| `Data.requireServer`, `Data.registerCourse`, `cancelCourse`, `saveRegistration` | Data 직접 호출에도 키를 요구한다. 신청은 실제 이수 내역으로 선수과목을 검사하고 신청·취소 결과는 TXT 교체에 성공한 뒤 메모리에 반영한다. |
| `Server.requireAdmin`, `Data.addStudent`, `deleteStudent`, `addCourse`, `deleteCourse` | 관리 작업은 서버에서 권한을 검사하고 Data에서 중복과 삭제 참조를 확인한다. |

## 검증 결과와 재현

Linux에서 OpenJDK 21의 컴파일러 모듈로 기존 소스와 변경 소스를 각각 세 프로젝트 단위로 컴파일했다. 변경 소스에는 `-source 8 -target 8`을 적용했다. 실제 `rmiregistry`, Data, Server 및 콘솔 Client를 루프백에서 개별 프로세스로 실행했다. 검증에는 별도 데이터 디렉터리를 사용했으며 Windows CMD 배치 파일은 Linux 환경에서 직접 실행할 수 없어 Windows에서의 실제 동작은 미검증이다.

| ID | 실제 확인한 결과 |
| --- | --- |
| T01–T02 | 기존 학생과 별도로 등록한 관리자 로그인 성공. 잘못된 비밀번호는 실패 |
| T03–T04 | 누락·위조 토큰 거절. Server의 세션 수명을 1초로 설정해 만료 확인. 로그아웃 토큰 재사용 거절 |
| T05 | 학생 토큰으로 학생·과목 추가·삭제 거절. 전체 학생 목록과 과목별 신청자 조회(메뉴 1·4)는 학생에게도 허용 |
| T06–T07 | Registry·Data·Server를 모두 종료하고 재시작해 신청 유지 확인. 취소 후 다시 재시작해 취소 상태 확인 |
| T08–T10 | 학생과 과목의 추가·삭제 및 재시작 후 조회. 중복 ID, 없는 ID, 불완전한 학생 행, 잘못된 시간과 선수과목 ID 거절 |
| T11–T12 | 선수과목을 신청만 한 학생은 후속 과목 신청 거절, 기존 이수 목록에 선수과목이 있는 학생은 신청 성공 |
| T13–T14 | 중복, 이미 이수, 시간 충돌 거절. 신청·이수·선수과목 참조가 있는 레코드의 삭제 제한 확인 |
| T15 | 기존 계정 3개를 모두 이전하고 행 구조 및 salt의 고유성을 확인. 별도로 계산한 PBKDF2 결과와 저장 해시가 일치 |
| T16 | 다른 학생의 상세·신청·이수 조회 및 신청·취소 호출 거절 |
| T17 | Client와 같은 RMI 경로에서 Data의 모든 원격 메서드를 직접 호출. 키 누락, 위조 키 및 Client 토큰으로는 접근 불가 |
| 추가 | 동일 학생·과목에 대한 동시 신청 두 건 중 한 건만 성공. 신청 TXT 경로에 디렉터리를 두어 저장 실패를 유도하고 메모리·파일 상태 유지 확인. 학생·관리자 콘솔 메뉴와 종료를 실행해 확인 |

`tests/RmiChecks.java`는 원격 API 검증에 사용한 드라이버다. 학생 `20100123`과 관리자 `testadmin`을 사용하고(시연 데이터에는 없으므로 테스트 사본에서 오프라인 `add`로 만든다) 비밀번호는 터미널에서 입력한다. 변경된 데이터가 없는 테스트 사본에서 시작한다. 아래 `main`이 끝나면 전체 프로세스를 종료·재시작한 뒤 `restarted`를 실행한다. 다시 종료·재시작한 뒤 `cancelled`를 실행한다. 각 모드에서 `PASS`가 출력된다.

```bat
javac -encoding UTF-8 -cp Server\bin -d Server\bin tests\RmiChecks.java
java -cp Server\bin RmiChecks main
java -cp Server\bin RmiChecks restarted
java -cp Server\bin RmiChecks cancelled
```

### 가입 및 초기화 검증

별도 데이터 사본에서 실제 Registry, Data, Server, Client를 실행해 확인했다.

| 시나리오 | 결과 |
| --- | --- |
| 기존 학적이 있는 학생의 가입 및 로그인 | 콘솔에서 비밀번호 확인 불일치를 거절했다. 두 입력이 일치하면 가입됐고 Data를 다시 시작하지 않고도 로그인했다. |
| 중복 가입·입력 검증 | 같은 학번에 동시에 가입 요청을 보내 한 건만 성공했다. 중복 요청으로 기존 비밀번호가 바뀌지 않았다. 미등록 학번, 12자 미만 비밀번호, 관리자 ID의 학생 가입 및 Data 키 없는 직접 가입 요청을 거절했다. |
| 재시작 후 가입 정보 유지 | Registry·Data·Server를 모두 재시작해 새 계정으로 다시 로그인했고 학생 역할과 중복 거절을 확인했다. |
| 오프라인 초기화 | Data 실행 중 초기화를 거절했다. 확인 입력 불일치 시 파일이 그대로였다. 초기화 후 새 비밀번호로 로그인했고 기존 비밀번호는 거절됐으며 관리자 역할은 유지됐다. |

자동 검증은 기존 계정이 없는 `20100124`가 있는 테스트 사본에서 실행한다. 최초 `signup` 완료 후 Registry·Data·Server를 모두 재시작하고, 같은 비밀번호로 `signup-restarted`를 실행한다.

```bat
javac -encoding UTF-8 -cp Server\bin -d Server\bin tests\RmiChecks.java
java -cp Server\bin RmiChecks signup
java -cp Server\bin RmiChecks signup-restarted
```

만료를 재현하려면 실행기를 종료한 후 루트 CMD에서 아래와 같이 세션 수명을 1초로 줄여 재실행한다. 실행기가 준비되면 다른 CMD에서 루트로 이동해 `java -cp Server\bin RmiChecks expiry`를 실행한다. 검증 후 실행기를 종료하고 옵션을 해제한다.

```bat
set "JAVA_TOOL_OPTIONS=-Drmi.sessionSeconds=1"
run.bat
set "JAVA_TOOL_OPTIONS="
```

저장 실패는 테스트 사본에서만 재현한다. `cancelled`가 성공한 다음 `Registrations.txt`를 다른 이름으로 옮겨 보관하고 같은 자리에 디렉터리를 만든다. `java -cp Server\bin RmiChecks failure`로 확인하고 디렉터리를 비운 뒤 원본 파일명을 복구한다.

## 발표 화면 캡처 순서

1. `run.bat`을 실행하고 Registry, Data, Server의 준비 메시지와 Client 첫 메뉴가 표시된 화면을 캡처한다.
2. 미가입 학번으로 가입과 중복 거절을 보여 준다. 학생 `20100123`으로 잘못된 비밀번호와 정상 로그인 결과를 차례로 보여 준다. 메뉴 5에서 이수 과목 `17651`을 확인한다.
3. 메뉴 6에서 `17654` 신청 성공을 보여 주고 같은 과목을 다시 신청해 중복 거절을 확인한다. `17653`을 신청해 시간 충돌을 확인한다.
4. 전체 프로세스를 재시작하고 메뉴 3에서 `17654`가 유지됨을 확인한다. 메뉴 7로 취소하고 다시 재시작한 뒤 메뉴 3에서 사라진 결과를 캡처한다.
5. 관리자 로그인 후 메뉴 8 및 10으로 임시 학생과 과목을 추가한다. 메뉴 1 및 2로 변경을 확인하고 선수과목 미이수 오류를 보여 준다. 참조가 없는 임시 레코드는 메뉴 9 및 11에서 삭제한다. T03·T05·T16·T17은 테스트 드라이버의 `PASS` 화면으로 보여 줄 수 있다.

## 변경된 파일

| 경로 | 역할과 변경 이유 |
| --- | --- |
| `Client/src/Client.java` | 기존 콘솔 메뉴와 출력 유지. 토큰 사용, 종료 시 로그아웃, 관리자 메뉴와 오류 표시 추가 |
| `Client/src/ServerIF.java`, `Server/src/ServerIF.java` | Client–Server 간 로그인·로그아웃·토큰·관리 API를 일치시킴 |
| `Server/src/Server.java` | 무작위 토큰과 세션 수명, 관리자·본인 권한 확인, Data 키 전달, 요청자 기반 로깅 |
| `Server/src/SystemLogger.java` | 동시 요청 시 로그 쓰기를 직렬화 |
| `Server/src/DataIF.java`, `Data/src/DataIF.java` | Server–Data 원격 메서드에 공유 키와 관리 API 추가 |
| `Data/src/Data.java` | 키 검사, 신청 TXT 복원·갱신, 선수과목 및 삭제 참조 검사, 학생·과목 관리 |
| `Data/src/AccountList.java` | 해시 검증, 가입 저장 및 메모리 반영, 오프라인 계정 등록·초기화·이전, 서버 키 생성 |
| `Data/src/TextStore.java` | 파일 기록과 원자적 교체 공통 처리 |
| `Data/src/Course.java` | 기존 표시 형식을 보존하면서 과목 저장 시 요일과 시간을 포함하는 변환 추가 |
| `Data/src/StudentList.java`, `Data/src/CourseList.java` | UTF-8로 읽고 빈 줄을 건너뛰어 기존 TXT와 새로 저장한 TXT 모두 로드 |
| `Data/data/Accounts.txt` | 기존 계정의 행을 해시 형식으로 전환 |
| `.gitignore` | 로컬 Data 잠금 파일 제외 |
| `compile.bat`, `run.bat` | Windows CMD에서 전체 컴파일, 공유 키 생성, 준비 확인, 순차 실행을 자동화 |
| `tests/RmiChecks.java` | 권한, 재시작 영속성, 선수과목 및 동시 요청 검증 드라이버 |
| `REFACTORING_REPORT.md` | 피드백 대응, 아키텍처, 운영·재현 절차 기록 |

## 남은 한계

- 기존 RMI는 TLS를 사용하지 않는다. 비밀번호, 세션 토큰, 공유 키가 RMI 연결에서 암호화되지 않으므로 같은 머신에서 신뢰 가능한 환경으로 실행하는 과제 구성이다. 공유 키는 해당 Data와 Server 프로세스에만 제공한다.
- 세션은 Server 메모리에 저장된다. 기본 유효기간은 발급 후 30분이며 로그아웃하거나 Server를 재시작하면 기존 토큰이 무효화된다. 요청 시작 시 세션을 검증하므로 이미 검증을 통과한 진행 중 요청까지 취소하지는 않는다.
- 기존 공개 커밋의 평문 계정 정보는 기준 소스의 Git 이력에 남는다. 기존 비밀번호로 로그인할 수 있게 이전했으므로 공개된 예제 비밀번호는 실제 환경에서 재사용하면 안 된다.

- 학생 가입은 학적이 있으면 계정만, 없으면 학적과 계정을 함께 만든다. 본인 확인 절차가 없으므로 학번을 아는 타인이 먼저 계정을 만들 수 있고, 운영 환경에는 별도의 본인 확인이 필요하다.

## 로그인 오류 진단 (2026-12-01)

### 증상과 확인한 원인

사용자 본인 학번(문서에는 기재하지 않음)으로 가입 후 로그인하면 `Invalid ID or password.`가 반복되었다. 실제 작업 폴더를 확인한 결과 원인은 해싱이 아니라 **학적 데이터 부재**였다.

- `Data/data/Students.txt`에 해당 학번의 학적이 없다. 가입은 기존 학적에 계정을 연결하는 절차이므로 Data가 `Student not found.`를 반환하고 계정을 만들지 않는다. 이어서 로그인하면 계정이 없으므로 `Invalid ID or password.`가 정상 출력된다.
- `Accounts.txt`에는 예제 STUDENT 계정 3개만 있고 ADMIN 계정이 없어, 관리자 메뉴 8로 학적을 추가할 수도 없는 상태였다.
- `Student not found.`는 비밀번호를 두 번 입력한 뒤에야 출력되어 가입이 된 것처럼 오해하기 쉬웠다.
- 사용자가 띄워 둔 Registry·Data·Server에 실제 Client로 같은 학번의 가입·로그인을 보내 위 두 메시지를 그대로 재현했다.
- 해싱은 정상이다. 임시 파일에서 저장 직후, 파일 재로딩 후, 한글 비밀번호 모두 로그인에 성공했고 틀린 비밀번호와 뒤 공백이 붙은 비밀번호는 거절되었다. 알고리즘(PBKDF2WithHmacSHA256, 600,000회)은 변경하지 않았다.
- 창을 X로 닫았을 때 숨김 프로세스가 남아 1099 포트가 막히는지도 확인했으나 프로세스가 남지 않아 `run.bat`은 수정하지 않았다.

### 변경 내역

진단 후 회원가입 요구사항을 "학적이 없는 신규 학번도 가입 가능"으로 확정해 가입 흐름을 아래처럼 바꿨다. 새 Java 파일은 추가하지 않았다.

| 파일·메서드 | 변경 | 이유 |
|---|---|---|
| `ServerIF`·`DataIF`(양쪽 사본), `Server.registerStudentAccount` | 인자 `studentInfo`("이름 성 학과", 기존 학적이면 `null`) 추가. Server는 그대로 Data에 전달 | 학적 정보와 계정을 한 번의 요청으로 함께 등록 |
| `Data.registerStudentAccount` | 학적 있음 → 계정만 생성. 학적 없음 + `studentInfo` 없음 → `Student not found.`. 학적 없음 + `studentInfo` 있음 → 학적과 계정 함께 등록. 계정 존재 → 중복 거절 | 가입 판단·검증·저장은 모두 Data에서 수행 |
| `Data.registerStudentAccount` 저장 순서 | `Students.txt` 저장 → `Accounts.txt` 저장. 계정 저장이 실패하면 `Students.txt`를 이전 내용으로 되돌리고 메모리에는 학적을 추가하지 않음 | 두 파일 중 하나만 반영되는 상태 방지. 되돌리기까지 실패해도 남는 것은 "계정 없는 학적"(관리자 추가와 같은 정상 상태)이며, 재가입 시 계정만 생성됨 |
| `Client.registerStudentAccount` | 학번·비밀번호·확인 입력 → 서버가 `Student not found.`를 주면 이름·성·학과를 추가로 입력받아 다시 요청 | 기존 학생은 입력 항목이 늘지 않음 |
| `tests/RmiChecks.java` | 새 인자(`null`) 반영, 관리자 ID로 학생 정보를 넣은 가입 시도 거절 검사 1줄 추가 | 기존 검사 유지 |
| `Client.input` | 입력 맨 앞의 UTF-8 BOM(U+FEFF) 제거 | Windows PowerShell에서 입력을 파이프로 넘기면 첫 줄에 BOM이 붙어 메뉴 선택이 `Invalid choice.`가 됨. 비밀번호는 trim·대소문자 변환을 하지 않음 |

### 신규 학번으로 회원가입하는 절차

1. `run.bat` → `2. Register Student Account` → 학번, 비밀번호(12자 이상), 확인 입력
2. `New student ID. Enter student information.`이 나오면 이름(First name), 성(Last name), 학과(Department)를 각각 한 단어로 입력
3. `Student account created. Choose Login to sign in.` 확인 → `1. Login`으로 바로 로그인

학적이 이미 있는 학번은 2단계 없이 계정만 생성된다. 신규 학생의 이수 과목은 비어 있으며, 이수 이력은 관리자가 관리한다. 관리자 계정은 여전히 오프라인 `AccountList add`로만 발급된다.

### 검증 결과 (테스트 사본, 원본 데이터 미변경)

실행 환경: Windows 11, Temurin JDK 17.0.17. Client 입력은 `run.bat`에 파일로 리다이렉트해 실제 Client 코드 경로로 전달했다. 비밀번호 숨김 입력(`Console.readPassword`)은 실제 콘솔에서 Client가 프롬프트까지 뜨는 것은 확인했으나 키 입력 자동화가 불가해 사용자 직접 확인이 필요하다.

| 번호 | 결과 | 비고 |
|---|---|---|
| A01 | PASS | `compile.bat`, `run.bat` 준비 메시지 |
| A02 | PASS | `20100124` 가입, 계정 행 1개 추가 |
| A03 | PASS | 즉시 로그인, 학생 메뉴·과목 조회·수강신청. ID 앞뒤 공백은 정리됨 |
| A04 | PASS | 다른 비밀번호 거절 |
| A05 | PASS | (변경된 요구사항) 학적 없는 신규 테스트 학번 → 학생 정보 입력 → 학적·계정 함께 등록 → 로그인·수강신청(17653)·선수과목 미이수 거절(17651) → 재시작 후 로그인·신청 내역 유지 |
| A05-b | PASS | 잘못된 학생 정보(이름에 공백) → `Invalid student information.`, 잘못된 학번 → `Invalid student ID.`, 두 경우 모두 파일 변경 없음 |
| A05-c | PASS | `Accounts.txt` 읽기 전용으로 계정 저장 실패 유도 → 가입 실패, `Students.txt` 해시 동일·임시 파일 없음. 같은 세션 재시도 시에도 학생 정보를 다시 요청(메모리 일관). 쓰기 허용 후 재가입 성공, 학적 행 1개 |
| A05-d | PASS | 관리자 ID `testadmin`으로 학생 정보를 넣어 가입 → 중복 거절, `Students.txt`에 행 생성 안 됨 (RmiChecks signup) |
| A06 | PASS | 중복 가입 거절, 기존 비밀번호 유지 |
| A07 | PASS | 12자 미만, 확인 불일치 각각 거절 |
| A08 | PASS | 전체 재시작 후 로그인 |
| A09 | PASS* | 초기화 후 새 비밀번호 성공·이전 비밀번호 거절·역할 유지. *대화형 `AccountList reset` 대신 같은 `savePassword` 경로를 테스트 하네스로 호출. 비대화형 입력 시 `reset/add`가 거절되는 것은 확인 |
| A10 | PASS | 관리자 메뉴·학적 추가, 학생의 관리자 기능 거절 (Client 및 RmiChecks T05) |
| A11 | PASS | RmiChecks T03(누락·위조·만료), T04(로그아웃) |
| A12 | PASS | 신청·취소 후 재시작 시 내역 유지 |
| A13 | PASS | RmiChecks T08–T14 |
| A14 | PASS | 종료 후 `run.bat` 6회 재실행, 창 닫기 후에도 잔여 프로세스 없음 |
| 실제 키보드 입력 | 미실행 | 숨김 비밀번호 입력으로 가입→로그인은 사용자 확인 필요 |

## 제출·시연 정리 (2026-12-01)

### 변경 내역

| 파일 | 변경 | 이유 |
|---|---|---|
| `Server.getAllStudentData`, `Server.getRegisteredStudents` | `requireAdmin` → `requireSession` | 기존 기능 복원: 메뉴 1(List Students)·4(List Registered Students by Course)를 로그인한 학생도 사용. 토큰 검증은 유지 |
| `Client.showMenu` | 메뉴 1·4를 학생에게도 표시 | 위와 동일. 메뉴 8–11(학생·과목 추가·삭제)은 관리자에게만 표시되고 Server에서도 `requireAdmin`으로 거절 |
| `tests/RmiChecks.java` T05 | 학생의 메뉴 1·4 조회 허용 확인, 학생의 학생 삭제·과목 추가·과목 삭제 거절 검사 추가 | 권한 변경 반영 |
| `README.md` | 실행 방법, 시연용 계정, 메뉴 권한, 과목·시연 시나리오 | 제출·시연 안내 |

### 데이터 정리

- 정리 전 `Data/data`의 모든 TXT 파일을 백업했다.
- 테스트 과정에서 생성된 임시 학번 1개(학적·계정·수강신청 1건)만 삭제했다. 다른 학생 17명과 과목 7개는 원래대로이다. 수강신청이 남지 않아 `Registrations.txt`는 처음 상태처럼 없는 파일로 두었다(Data는 파일이 없으면 빈 신청 목록으로 시작한다).
- 예제 학생 계정 3개(`20100123`, `20090421`, `20110512`)는 기존 `AccountList.savePassword` 경로로 시연용 비밀번호를 재설정했다. 역할과 이수 과목은 그대로이다. 시연용 관리자 `admin`을 추가했다. `Accounts.txt`에는 `ID ROLE salt hash`만 저장된다. ID와 비밀번호는 `README.md`에 있다.

### 최종 확인 (정리된 데이터의 사본, `run.bat`으로 실행)

| 항목 | 결과 |
|---|---|
| 예제 학생 3명과 `admin` 시연 비밀번호 로그인, 틀린 비밀번호 거절 | PASS |
| 학생 메뉴 1–7: 학생 목록, 과목 목록, 본인 신청 내역, 과목별 신청자, 이수 과목, 신청, 취소 | PASS |
| 수강신청 검사: 선수과목 미이수 거절(`20090421`→17655, `20110512`→17655), 시간 충돌, 이미 이수한 과목 | PASS |
| 학생의 메뉴 8 접근 → `Administrator permission required.` | PASS |
| 관리자: 학생·과목 추가 및 삭제, 학번을 지정한 3·5번 조회 | PASS |
| 재시작 후 신청 내역 유지, 취소 후 초기 상태 복귀 | PASS |
| RmiChecks main / restarted / cancelled / expiry | PASS |
| 숨김 비밀번호를 키보드로 직접 입력 | 사용자 확인 완료(회원가입·로그인 성공 보고) |
