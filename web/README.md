# Secret QR 웹

HTTPS 웹사이트 주소를 QR로 만들고, 스캔한 사람이 앱 설치 없이 Secret Page를 열 수 있는 웹입니다.

## Windows에서 실행하기

Node.js 24 이상 LTS와 npm이 필요합니다. `npm.cmd`를 찾을 수 없다면 Windows PowerShell에서 Node.js를 설치합니다.

```powershell
winget install --id OpenJS.NodeJS.LTS --exact --source winget
```

위 명령을 사용할 수 없는 경우 [Node.js 공식 다운로드](https://nodejs.org/en/download)에서 LTS Windows Installer(`.msi`)를 설치합니다. 설치가 끝나면 PowerShell 창을 닫고 새 창을 연 뒤 이 저장소의 `web` 폴더에서 다음 명령을 실행합니다.

```powershell
node --version
npm.cmd --version
npm.cmd ci
npm.cmd run dev
```

터미널의 `Local` 주소를 엽니다. 기본 주소는 `http://localhost:5173/`입니다. 종료하려면 PowerShell에서 `Ctrl+C`를 누릅니다.

1. **예시로 체험하기**를 눌러 QR을 만든 뒤 **Secret Page 열기**를 누릅니다. 몰입캠프 전시 안내와 상단의 **일반 브라우저로 이어서 열기** 버튼을 볼 수 있습니다.
2. 제작 화면에서 실제 HTTPS 주소를 입력하고 **Secret QR 만들기**를 누릅니다. **PNG 다운로드**로 QR 이미지를 저장할 수 있습니다.
3. 외부 HTTPS 주소도 지원 브라우저에서는 Secret Page 안에서 바로 불러옵니다. 목적지 도메인과 상단의 원본 열기 버튼은 계속 표시됩니다.

## 휴대폰 카메라로 확인하기

PC와 휴대폰을 같은 Wi-Fi에 연결한 뒤 아래 명령으로 서버를 다시 시작합니다.

```powershell
npm.cmd run dev -- --host 0.0.0.0
```

PC 브라우저에서 터미널에 나온 **Network** 주소를 열고 **그 주소에서 QR을 새로 만듭니다.** 이후 휴대폰 카메라로 스캔합니다. `localhost`에서 만든 QR의 주소는 만든 PC에서만 열립니다. 휴대폰 접속이 안 되면 게스트 Wi-Fi의 기기 간 통신 제한이나 Windows 방화벽의 사설 네트워크 접근을 확인합니다.

## Secret Page 동작

- HTTPS로 배포한 Secret Page를 `credentialless` iframe을 지원하는 브라우저에서 열면, 입력한 외부 사이트를 브라우저의 기존 쿠키·저장소와 분리된 공간에서 직접 불러옵니다. PC의 `localhost`도 개발 테스트에 사용할 수 있습니다.
- 사이트가 `Content-Security-Policy` 또는 `X-Frame-Options`로 삽입을 금지하면 그 정책이 적용됩니다. 분리 열람을 지원하지 않는 브라우저나 HTTP 네트워크 주소에서도 상단 버튼을 눌러 일반 탭에서 원본을 열 수 있습니다.
- 24시간은 QR의 유효기간과 별개로, 브라우저에서 링크를 연 시점부터 계산합니다. 새로고침 후에도 만료 시각은 유지됩니다. 만료되면 삽입된 페이지를 내리고 탭 닫기를 시도합니다. 브라우저가 탭을 닫을 수 없는 경우 종료 화면이 표시됩니다.
- 브라우저 자체의 시크릿 탭 전환과 방문기록 관리는 브라우저가 담당합니다.

## 빌드와 배포

```powershell
npm.cmd run lint
npm.cmd run build
npm.cmd run preview
```

`npm.cmd run build`가 만든 `web/dist` 폴더를 HTTPS 정적 호스팅에 배포합니다. 배포된 주소에서 QR을 다시 만들면 외부에서도 스캔할 수 있습니다. QR 생성과 열람은 브라우저에서 이루어지고, 대상 URL은 Secret Page 주소의 프래그먼트에 담깁니다.
