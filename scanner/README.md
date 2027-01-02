# SecretQR 로컬 테스트 매뉴얼

## 1. 서버 켜기

Windows에서 ZIP을 모두 압축 해제한 뒤 scanner 폴더의 START.cmd를 더블클릭한다. Node.js 24가 필요하다. npm install은 필요 없다. 검은 창에 SecretQR 주소가 나오면 창을 켜둔 채 Chrome에서 http://127.0.0.1:3000 을 연다. VS Code를 쓴다면 scanner 폴더에서 터미널을 열어 node server.js 를 실행해도 된다. 두 가지 중 하나만 실행한다.

- Port 3000 is busy가 나오면 이미 실행 중인 SecretQR 주소를 확인한다. 본인이 시작한 이전 서버만 Ctrl+C로 종료한다.
- 연결이 거부되면 터미널에 실행 메시지가 유지되는지 확인한다. index.html을 더블클릭하면 서버와 확장이 연결되지 않는다.
- QR 인식 자체는 기기에서 처리한다. 외부 사이트 열기와 Google 검사에는 인터넷이 필요하다.

## 2. 이미지로 먼저 시험하기

이미지 → 이미지 선택 → samples 폴더의 파일을 하나씩 선택한다. 끌어놓기와 캡처한 이미지 Ctrl+V도 시험할 수 있다.

| 파일 | 기대 결과 |
| --- | --- |
| web.png | example.org와 열기, Secret Page로 열기, Safety Check 버튼 표시 |
| warning.png | Safety Check에서 암호화되지 않은 HTTP 경고. 열기 선택 후 취소 가능 |
| wifi.png | Camp, WPA, 숨긴 비밀번호. 비밀번호 보기를 누르면 demo1234 표시 |
| phone.png | tel:123 표시, 자동 전화 없음 |
| text.png | SecretQR 텍스트와 복사 버튼 표시 |

web.png에서 열기를 누르면 일반 탭에서 example.org가 열린다. 스캔만 했을 때 자동으로 열리지 않아야 한다. 초기화와 새로고침으로 결과가 지워지는지도 확인한다. 복사한 값은 운영체제 클립보드에 남을 수 있다.

## 3. 카메라

휴대폰에 web.png를 띄우고 PC에서 카메라 → 카메라 시작 → 허용을 누른다. QR 전체와 흰 여백이 나오게 비춘다. 인식되면 카메라가 꺼지고 주소가 표시된다. 실패하면 주소창의 사이트 설정에서 카메라 권한을 확인하고 화상회의 앱을 닫은 뒤 다시 시도한다.

## 4. Chrome 확장 선택 설치

1. 설치 전에 web.png를 스캔하고 Secret Page로 열기 → 나중에를 눌러 일반 탭으로 강제 이동하지 않는지 확인한다.
2. 설치를 원하면 Chrome 일반 창 주소창에 chrome://extensions 를 입력한다. 개발자 모드를 켜고 압축해제된 확장 프로그램을 로드에서 scanner 안의 extension 폴더를 선택한다. manifest.json이 있는 폴더다.
3. 확장 ID는 obmihgejcnlngnkikjnbfhomeldiniad 로 고정돼 있다. 코드를 수정할 필요가 없다. 이 폴더를 옮기면 다시 로드해야 할 수 있다.
4. http://127.0.0.1:3000 을 새로고침하고 web.png를 다시 선택한다. Secret Page로 열기를 누르고 새 창의 시크릿 표시와 주소를 확인한다. 실패하면 확장 활성화 여부, 시크릿 모드 사용 제한과 확장 세부정보를 확인한다.
5. 설치를 원하지 않으면 복사 → Ctrl+Shift+N → 주소창에 붙여넣기를 사용한다. 확장은 자동 삭제되지 않는다. 테스트 후에는 chrome://extensions 에서 직접 삭제할 수 있다.

## 5. 검사와 개인정보

기본 실행은 로컬 주소 규칙만 적용한다. 외부 검사 미완료는 Google 평판 조회가 되지 않았다는 뜻이다. 실제 피싱 링크 대신 샘플만 사용한다. 외부 검사를 선택하면 URL이 로컬 서버와 Google로 전송될 수 있다. 인증 토큰, 개인 초대 링크 등은 전송하지 않는다.

Google Safe Browsing v5 키가 있는 경우 기존 서버를 종료하고 PowerShell 7.1 이상에서 아래 명령을 한 줄씩 실행한다. 파일이나 소스에 키를 저장하지 않는다.

~~~powershell
$env:SAFE_BROWSING_KEY = Read-Host "API key" -MaskInput
node server.js
~~~

테스트 후 Ctrl+C로 서버를 멈추고 해당 PowerShell 창을 닫는다. 검사 결과는 안전 보증이 아니다. 외부 사이트 화면 미리보기와 자동 리디렉션 추적은 없다. 결과 목록은 저장하지 않는다. Google 조회 결과만 서버 메모리에서 주소 원문 대신 임시 키로 계산한 식별자로 제한 시간 동안 캐시한다.

## 6. 수정 후 다시 시험하기

- public 안의 화면 또는 스타일 수정 후 Ctrl+F5로 새로고침한다.
- server.js 수정 후 Ctrl+C로 종료한 다음 node server.js 로 시작한다.
- 확장 변경 후 chrome://extensions 의 새로고침 아이콘을 누르고 스캐너 탭도 새로고침한다.
- node --test 로 자동 테스트를 실행한다. 실제 웹캠과 시크릿 창은 직접 확인한다.
- 모바일 앱 메뉴는 소개용 예시 화면이며 실제 캡처와 Google Play 링크는 준비 중이다.
- 수정 요청은 사용 브라우저, 누른 버튼, 기대한 결과, 실제 결과를 적어 전달한다. 화면 캡처에서 개인 주소와 비밀번호는 가린다.
