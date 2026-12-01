# Java RMI 학사지원 시스템

Client–Server–Data 3계층 Java RMI 수강신청 시스템이다. 로그인은 Server가 발급하는 세션 토큰으로 처리하고, 비밀번호는 Data에서 PBKDF2(salt 포함) 해시로만 저장한다. 설계와 변경 내역은 [REFACTORING_REPORT.md](REFACTORING_REPORT.md)에 정리되어 있다.

## 실행 (Windows CMD, JDK 17 이상)

```cmd
cd /d "%USERPROFILE%\OneDrive\Desktop\github-projects\rmi-project"
compile.bat
run.bat
```

`run.bat`이 Registry, Data, Server를 차례로 시작한 뒤 같은 창에서 Client를 실행한다. 첫 화면에서 `3`, 메뉴에서 `X`를 선택하면 실행기가 시작한 프로세스가 모두 종료된다.

## 시연용 계정

> 시연 전용 비밀번호다. `Accounts.txt`에는 해시만 저장되며, 실제 운영 환경에서는 재사용하지 않는다.

| ID | 비밀번호 | 권한 | 이름 / 학과 | 이수 과목 |
|---|---|---|---|---|
| `20100123` | `DemoStudent01` | STUDENT | Hwang Myunghan / CS | 12345, 23456, 17651, 17652 |
| `20090421` | `DemoStudent02` | STUDENT | Kim Jason / EE | 17651, 17652, 17653, 17654 |
| `20110512` | `DemoStudent03` | STUDENT | Park Hongsun / CS | 12345, 23456, 17652, 17654 |
| `admin` | `DemoAdmin2026` | ADMIN | – | – |

나머지 예제 학생 14명은 학적만 있고 계정이 없다. 첫 화면의 `2. Register Student Account`로 계정을 만들 수 있으며, 학적이 없는 신규 학번은 이름·성·학과를 함께 입력해 학적과 계정을 동시에 등록한다.

## 메뉴와 권한

| 메뉴 | 학생 | 관리자 |
|---|---|---|
| 1. List Students | O | O |
| 2. List Courses | O | O |
| 3. List Registered Courses by Student | 본인 | 학번 지정 |
| 4. List Registered Students by Course | O | O |
| 5. List Completed Courses by Student | 본인 | 학번 지정 |
| 6. Register Course / 7. Cancel Course | 본인 | 학번 지정 |
| 8–11. 학생·과목 추가 및 삭제 | 거절 | O |

권한 검사는 Server에서 토큰으로 수행한다. Client 메뉴에 보이지 않는 번호를 입력해도 Server가 거절한다.

## 과목 목록과 시연 시나리오

| 과목 | 이름 | 시간 | 선수과목 |
|---|---|---|---|
| 12345 | Java_Programming | MON 9–11 | – |
| 23456 | C++_Programming | MON 11–13 | – |
| 17651 | Models_of_Software_Systems | TUE 9–11 | 12345 |
| 17652 | Methods_of_Software_Development | TUE 11–13 | 23456 |
| 17653 | Managing_Software_Development | WED 9–11 | – |
| 17654 | Analysis_of_Software_Artifacts | WED 10–12 | 17651 |
| 17655 | Architectures_of_Software_Systems | THU 13–15 | 12345, 17651 |

- **선수과목 검사:** `20090421`로 `17655` 신청 → `Missing completed prerequisite: 12345`
- **정상 신청과 시간 충돌:** `20100123`로 `17653` 신청 → `Registration completed.`, 이어서 `17654` 신청 → `Schedule conflict.`
- **이미 이수한 과목:** `20100123`로 `12345` 신청 → `Course already completed.`
- **관리자 기능:** `admin`으로 메뉴 8에서 `demo01 Test Student CS` 추가 → 메뉴 1에서 확인 → 메뉴 9로 삭제
- **영속성:** 신청 후 `X`로 종료하고 `run.bat`을 다시 실행하면 메뉴 3에서 신청 내역이 유지된다. 시연 후에는 메뉴 7로 취소해 초기 상태로 되돌린다.

## 비밀번호 초기화 / 관리자 추가

`run.bat`을 종료한 상태에서 프로젝트 루트에서 실행한다. 비밀번호는 화면에 표시되지 않는 프롬프트에서 두 번 입력한다.

```cmd
java -cp Data\bin AccountList reset Data\data\Accounts.txt 20100123
java -cp Data\bin AccountList add Data\data\Accounts.txt newadmin ADMIN
```
