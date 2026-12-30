# 바로도면 · BaroCad

한국어 전기 도면을 위한 Android 오프라인 2D 뷰어입니다. Android 9 이상, arm64-v8a를 대상으로 합니다. 도면 파일을 읽기 전용으로 열고 메모와 측정 기록은 앱 내부에 저장합니다. 앱에서 인터넷 권한, 광범위한 저장소 권한 또는 계정을 요청하지 않습니다.

**2.1.1 · versionCode 6**
개발자 이준호 · [문의](mailto:imdae5813@gmail.com) · [개인정보 처리방침](docs/index.html) · [사용법](assets/Guide.txt) · [GNU GPL v3 이상](LICENSE)

![전등설비 평면도와 탭을 표시한 앱 화면](docs/plan.png)

## 사용할 수 있는 기능

- DWG와 ASCII DXF 열기, 한글 표시, 뷰포트에 맞춘 부분 렌더링, 확대와 이동, 레이어 필터, 외부참조 연결
- 하위 폴더를 포함한 도면 내부 문자 검색, 검색 위치 이동과 썸네일 생성
- 도면 탭과 모형·배치별 책갈피, 최근 파일, 즐겨찾기, 마지막 화면 복원
- 두 모형의 추가·삭제·공통 객체 비교, 평면 직사각형 뷰포트를 포함한 배치 표시
- 기기 안에 있는 TTF 또는 가로쓰기 SHX 일부를 가져와 도면별·스타일별 대체 글꼴 선택
- 점 맞춤, 거리와 면적 측정, 단위 보정, 손글씨와 벡터 PDF 내보내기

계정 가입, 광고, 인앱 결제, 후원 링크, 원격 분석 도구는 없습니다. 기기에서 선택한 파일 공급자나 사용자가 직접 실행한 브라우저, 메일 앱은 인터넷에 연결될 수 있습니다.

## 빠른 기능 확인

1. [연습 도면](tests/Plans) 폴더에서 Office_A.dwg, Office_A.dxf와 Office_B.dxf를 휴대폰의 별도 폴더에 복사하세요. 모두 가상의 도면입니다.
2. 폴더 추가 후 문자·미리보기에서 전기실 또는 L-04를 찾으세요. 검색어를 비우면 미리보기 목록이 나옵니다.
3. A에서 모형 ▾ → Detail로 이동한 뒤 책갈피를 저장하고 B를 여세요. 현재 B 탭에서 더보기 → 신·구 도면 비교 → A를 선택하세요.
4. Lighting.dxf와 Base.dxf를 같은 폴더에 놓고 폴더 추가로 열면 외부참조를 함께 연습할 수 있습니다.
5. [외부참조 및 색상 견본](tests/Display)으로 경로 우선순위, 동명 파일 선택, 화면 색상을 점검할 수 있습니다.

## 2.1.1 변경 사항

- 도면에 저장된 경로는 경로 확인과 파일명 추출에만 씁니다. 이름과 확장자를 대소문자 구분 없이 비교합니다. 확장자가 없는 이름은 DWG로 봅니다. 같은 폴더에서 시작해 하위 폴더 깊이순으로 찾으며, 같은 깊이의 후보가 여러 개면 사용자가 고릅니다. 다른 프로젝트로 자동 탐색 범위를 넓히지 않습니다.
- 중첩된 참조는 그 참조를 포함하는 도면의 폴더와 하위 폴더부터 찾습니다. 그다음 주 도면의 폴더와 하위 폴더를 확인합니다. 따로 선택한 보조 폴더도 탐색 대상입니다. Android 문서 제공자가 허용하는 범위만 읽습니다.
- 직접 연결한 파일은 유지하며, 열기 권한을 잃었거나 파일이 사라진 경우에만 자동 검색을 다시 시도합니다. 저장된 지정을 해제하려면 ‘자동 찾기 복원’을 사용하세요.
- 화면은 ACI 기본색, 24개 색상군과 명도 단계, 무채색 및 True Color RGB를 반영합니다. ACI 7은 배경에 따라 흑백으로 전환합니다. 참고한 [색상 번호와 모델 공간 RGB 자료](https://cadpilot.com/home/jump-on-c3d/jump-on-c3d/2018/03/22/identity-utility-and-colors-in-civil-3d/)를 기준으로 색상군을 계산합니다. CAD 버전, 화면 설정, 외부참조 페이드와 플롯 스타일 등은 일치하지 않을 수 있습니다. PDF와 비교 화면 색상은 이전과 같습니다.
- 화면의 가독성 보정은 더보기 → 도면 색상 → 기존 색상으로 선택합니다. 기존 미리보기는 도면을 다시 열 때 갱신합니다.

## 표시 한계

파일당 80 MiB, 참조 포함 240 MiB까지 읽습니다. 도면 구조, 압축 해제 후 크기와 기기 메모리에 따라 더 작은 도면도 열리지 않을 수 있습니다. 모형 객체는 최대 60만 개이며, 도면 폴더 한 곳에서 최대 2천 개 디렉터리와 2만 개 파일을 탐색합니다. 탭은 최대 6개로 메모리 상황에 따라 오래된 탭이 먼저 닫힙니다. 파일 내용이나 경로가 바뀌면 이전 책갈피와 메모가 연결되지 않을 수 있습니다.

검색은 읽힌 텍스트만 대상으로 합니다. 문자 윤곽선, 스캔 이미지와 지원하지 않는 객체의 내용은 검색할 수 없습니다. 파일 크기와 수정 시각이 같은 사본은 강제 새로고침이 필요할 수 있습니다. 원본을 외부에서 바꾼 경우 더보기에서 원본을 다시 읽으세요. 화면 글꼴을 바꿔도 PDF에는 내장 나눔고딕을 씁니다. SHX bigfont와 세로쓰기는 지원하지 않습니다. SHX 획과 문자 폭은 근사값입니다.

배치에서 보이는 길이는 종이 좌표를 따릅니다. 비직사각형 및 3D 뷰포트, 일부 프록시, 치수, 해치와 특수 객체는 생략되거나 다르게 표시될 수 있습니다. 비교 기능은 켜진 모형 객체의 좌표와 스타일을 대조합니다. 좌표 원점과 축척을 먼저 맞추세요. 이동과 수정은 삭제와 추가의 쌍으로 나타나며, 메모와 배치의 변경은 비교하지 않습니다. 중대한 판단은 승인된 원본과 대조하세요.

## 빌드

Linux x86-64, Bash, JDK 21, Android SDK Platform 36, Build Tools 36.0.0, NDK r28c (28.2.13676358), zip, unzip, xz, GNU make와 표준 C 컴파일 환경이 필요합니다. Android Studio의 Gradle 프로젝트 대신 명령줄 도구로 빌드합니다. 모든 도구 경로에 절대 경로를 사용하세요.

```bash
export SDK="$ANDROID_HOME"
export NDK="$SDK/ndk/28.2.13676358"
export BUNDLETOOL="$HOME/bundletool-all-1.18.2.jar"
bash tools/build.sh
```

- 번들 도구는 [공식 1.18.2 릴리스](https://github.com/google/bundletool/releases/tag/1.18.2)의 all JAR입니다. SHA-256은 .github/workflows/bundle.yml에서 확인할 수 있습니다. APK만 빌드하려면 BUNDLETOOL을 생략하세요.
- 기본 APK는 kr.barocad.viewer.preview 시험판이며 out/aligned.apk에 생성됩니다. 본인의 단일 키 PKCS12 경로를 KEYSTORE, 암호를 KEY_PASSWORD 환경 변수로 넘기면 out/BaroCad.apk로 서명합니다. 키와 암호를 저장소에 넣지 마세요.
- Play 번들 ID는 kr.barocad.viewer 입니다. 공개된 정확한 커밋으로 빌드할 때 SOURCE_COMMIT에 그 커밋의 40자리 해시를 지정하세요. 서명 키 환경 변수를 비워 두면 out/BaroCad.aab가 미서명 상태로 생성됩니다. 서명할 때만 KEYSTORE, KEY_PASSWORD와 KEY_ALIAS를 지정하거나 로컬 jarsigner로 나중에 서명하세요. Play에 올리는 각 업데이트의 versionCode를 증가시키세요.
- 워크플로의 수동 실행으로 서명 전 AAB와 소스 ZIP을 만들 수 있습니다. 공개 전에는 소스 ZIP 주소와 HTML 방침 주소가 비로그인 상태에서 열리는지 확인하세요. 다른 곳에 배포할 경우 AboutDialog.java의 저장소, 이메일, 패키지명, 워크플로와 문서를 새 배포에 맞춰 변경하세요.
- 빌드 조건을 바꾼 뒤에는 이전에 생성했던 out 폴더를 치우고 새로 빌드하세요. 앱 코드는 java/kr/field/viewer에, DWG 어댑터는 native/reader.c에 있습니다. Java 클래스의 패키지는 JNI 연결을 위해 앱 ID와 별도로 유지합니다.

## 검사

서명한 APK를 만든 뒤 bash tests/run.sh를 실행합니다. Python 3, GCC와 테스트 의존성 다운로드를 위한 네트워크가 필요합니다. 테스트는 호스트용 LibreDWG, Android 네이티브 그래픽 기반 Robolectric API 34, 합성 데이터 및 연습 도면을 이용합니다. 기기 자체와 Play 설치 테스트는 별도로 진행하세요.

tools/demo.py, tools/fixtures.py, tools/layouts.py, tools/xref_colors.py는 가상 DXF 자료를 만드는 선택 도구입니다. ezdxf를 사용합니다. 예제 DWG는 LibreDWG dxf2dwg에서 R2000으로 변환했습니다. tools/fontmap.py는 fontTools로 내장 글꼴의 PDF 매핑 표를 생성합니다. 필수 자료는 이미 소스에 포함되어 있습니다.

## 저작권과 배포

- 바로도면 © 2026 이준호. 앱 코드의 라이선스는 GNU GPL v3 또는 이후 버전입니다. 보증 없이 제공합니다. [전체 조건](LICENSE)을 확인하세요.
- [GNU LibreDWG 0.15](https://ftp.gnu.org/gnu/libredwg/libredwg-0.15.tar.xz) © Free Software Foundation, Inc. 및 기여자. GNU GPL v3 이상. 원본 소스 아카이브와 그 안의 저작권 고지, AUTHORS, COPYING을 third_party에 포함했습니다. 원본 SHA-256은 0be320387464f1ef272cd0fdfe89ef3cebe2f9e01de53371a98e4baf6e7784ac입니다.
- [나눔고딕](https://github.com/google/fonts/tree/main/ofl/nanumgothic) © 2010 NHN Corporation, [SIL Open Font License 1.1](assets/OFL.txt). 사용자 글꼴은 별도 배포하지 않습니다.
- 각 공개 버전의 소스는 해당 커밋에서 Code → Download ZIP으로 받거나 앱의 ⓘ → 소스코드 메뉴에서 내려받을 수 있습니다. 배포 파일을 제공하는 곳에도 같은 버전의 전체 소스 링크를 유지하세요. 앱 사용자가 소스를 함께 내려받을 필요는 없습니다.

