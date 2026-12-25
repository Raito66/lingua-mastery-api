# LinguaMastery API

[English](#english) | [繁體中文](#繁體中文)

---

## 繁體中文

### 專案簡介

LinguaMastery 後端 API，基於 Spring Boot 開發，提供語言學習平台所需的使用者驗證、單字書管理與學習記錄等功能。

### 技術棧

- **框架**：Spring Boot 4.2.1
- **語言**：Java 21
- **資料庫**：PostgreSQL
- **ORM**：Spring Data JPA / Hibernate
- **資料表版本管理**：Flyway
- **驗證**：JWT（JSON Web Token）
- **Email**：Resend HTTP API
- **建置工具**：Gradle
- **部署**：Render（後端）、Vercel（前端）

### 主要功能

- 使用者註冊 / 登入（JWT 驗證，持續使用會自動延長，90 天沒使用才需重新登入）
- 登出其他裝置
- Email 驗證（註冊後需驗證才能登入）
- 忘記密碼 / 重設密碼
- Rate Limiting（登入、改密碼 5 次/分鐘，註冊、寄信 3 次/10 分鐘，防止暴力攻擊）
- 密碼強度驗證（至少 8 碼，須含英文字母與數字）
- 單字書 CRUD（含重新命名與語言切換）
- 單字庫（日文 N5 709 字、日文 N4 667 字、英文基礎 376 字、多益核心 1,250 字，每個字都有例句和中文翻譯；新用戶驗證 Email 後自動擁有 N5 和英文基礎）
- 單字 CRUD
- CSV 批次匯入單字（含重複檢查、部分成功、UTF-8 / Shift-JIS 編碼自動偵測、每次 500 筆上限）
- 單字批次刪除
- 閃卡測驗與學習統計（全局 + 每本書獨立統計）
- 間隔重複複習系統（SRS / SM-2 演算法）
- 單字養成（每個單字是一隻生物，複習就是餵食，熟練度決定孵化與進化）
- 每日新單字目標（每本每天 1～1000 個，預設 10 個，達標後可繼續背）
- 每日學習 Streak（連續天數 + 今天背了幾個單字）
- 選擇題測驗（四選一，Fisher-Yates 隨機選項）
- 會員個人資料（顯示名稱編輯、密碼更改，改密碼後其他裝置會登出）

### 本地啟動

#### 前置條件

- JDK 21
- PostgreSQL（建立資料庫 `lingua_mastery`）
- IntelliJ IDEA（建議）

#### 設定環境

1. 在 `src/main/resources/` 建立 `application-local.yml`（此檔案已在 `.gitignore`，不會被提交）：

```yaml
spring:
  datasource:
    password: 你的資料庫密碼

resend:
  api-key: 你的_Resend_API_Key  # 從 resend.com 取得

jwt:
  secret: 你的JWT密鑰（至少32字元）

app:
  mail:
    from: "LinguaMastery <onboarding@resend.dev>"
```

2. IntelliJ Run Configuration → **Active profiles** 填入 `local`

#### 啟動

```bash
./gradlew bootRun --args='--spring.profiles.active=local'
```

伺服器預設運行於 `http://localhost:8080`

#### 測試

```bash
./gradlew test
```

測試使用內嵌 PostgreSQL，不需另外準備資料庫或 Docker。

#### 修改資料表

啟動時 Flyway 會自動建立和更新資料表。要改資料表時，除了改 Entity，也要在 `src/main/resources/db/migration` 新增下一號的 SQL 檔（例如 `V2__add_word_note.sql`）；已經上線的檔案不要再改。兩邊不一致時 `MigrationTest` 會失敗。

以前建立的本機資料庫，要先用 v1.0.9 啟動過一次，再更新到 v1.0.10 以後的版本，否則啟動時會出現 `missing column`。

### API 端點

| 方法   | 路徑 | 說明 |
|--------|------|------|
| POST   | `/api/auth/register` | 註冊 |
| POST   | `/api/auth/login` | 登入 |
| GET    | `/api/auth/verify` | Email 驗證 |
| POST   | `/api/auth/resend-verification` | 重寄驗證信 |
| POST   | `/api/auth/forgot-password` | 申請重設密碼 |
| POST   | `/api/auth/reset-password` | 重設密碼 |
| GET    | `/api/books` | 取得單字書列表 |
| POST   | `/api/books` | 建立單字書 |
| PUT    | `/api/books/{id}` | 更新單字書名稱 / 語言 |
| DELETE | `/api/books/{id}` | 刪除單字書 |
| GET    | `/api/books/{bookId}/words` | 取得單字列表 |
| POST   | `/api/books/{bookId}/words` | 新增單字 |
| PUT    | `/api/words/{wordId}` | 更新單字 |
| DELETE | `/api/words/{wordId}` | 刪除單字 |
| GET    | `/api/study/{bookId}` | 取得本次閃卡題目 |
| POST   | `/api/study/result` | 提交閃卡答題結果 |
| GET    | `/api/stats` | 取得學習統計 |
| GET    | `/api/stats/streak` | 取得連續天數、今日練習數、今天背了幾個單字 |
| GET    | `/api/stats/book/{bookId}` | 取得單一書本統計（練習次數、準確率、熟練度分布） |
| GET    | `/api/quiz/{bookId}` | 取得選擇題題目（四選一） |
| GET    | `/api/review/stats` | 取得各書今日複習數量 |
| GET    | `/api/review/{bookId}` | 取得本次 SRS 複習單字（`keepGoing=false` 時，達成今日目標後不再給新單字） |
| POST   | `/api/review/result` | 提交 SRS 複習結果（更新排程） |
| POST   | `/api/books/{bookId}/words/import` | CSV 批次匯入單字 |
| GET    | `/api/books/builtin` | 單字庫清單（含來源與授權連結） |
| GET    | `/api/books/builtin/{key}/words` | 預覽單字庫某一本的前 20 個單字 |
| POST   | `/api/books/builtin/{key}` | 加入內建單字本 |
| DELETE | `/api/words/batch` | 批次刪除單字 |
| GET    | `/api/profile` | 取得個人資料（email、顯示名稱） |
| PUT    | `/api/profile` | 更新顯示名稱 |
| PUT    | `/api/profile/password` | 更改密碼，回傳新的 token，其他登入失效 |
| POST   | `/api/profile/logout-others` | 登出其他裝置，回傳新的 token |
| PUT    | `/api/profile/daily-goal` | 設定每日新單字目標 |

### 開發規劃

順序可能調整，三個專案（API、Web、App）共用這份規劃。

**已完成**
- 閃卡、選擇題、間隔重複複習、單字養成與圖鑑
- 單字庫：日文 N5、N4，英文基礎、多益，共 3,002 字，都有例句和中文翻譯
- 每日新單字目標、連續學習天數
- 登入自動延長、登出其他裝置、忘記密碼
- 後端升級到 Spring Boot 4，資料表改用 Flyway 管理

**下一版**
- 會中文的人學日文：漢字單字只考讀音，並專練和中文意思不同的字（例如「手紙」是信、「新聞」是報紙）

**之後**
- 單字庫加入日文 N3～N1
- 匯入 Anki 單字本（`.apkg`）
- 分享自己的單字本
- 複習提醒通知
- 離線也能複習
- 成就徽章
- iPhone 版 App

---

## English

### Overview

Backend API for LinguaMastery, a gamified language learning platform. Built with Spring Boot, it provides user authentication, vocabulary book management, and learning statistics.

### Tech Stack

- **Framework**: Spring Boot 4.2.1
- **Language**: Java 21
- **Database**: PostgreSQL
- **ORM**: Spring Data JPA / Hibernate
- **Database migrations**: Flyway
- **Auth**: JWT (JSON Web Token)
- **Email**: Resend HTTP API
- **Build**: Gradle
- **Deploy**: Render (backend), Vercel (frontend)

### Features

- User registration / login with JWT (extended automatically while in use; expires after 90 days without use)
- Sign out other devices
- Email verification (required before login)
- Forgot password / password reset
- Rate limiting per IP (login and password change: 5/min, registration and emails: 3/10min)
- Password strength validation (min 8 chars, letters + numbers required)
- Vocabulary book CRUD (rename & language switch)
- Word library (709 Japanese N5, 667 Japanese N4, 376 basic English and 1,250 TOEIC words, each with an example sentence and its Chinese translation; new users get N5 and basic English after verifying their email)
- Word CRUD
- CSV batch import (duplicate check, partial success, UTF-8 / Shift-JIS auto-detection, 500 row limit)
- Batch word deletion
- Flashcard study and learning statistics (global + per-book)
- Spaced Repetition System (SRS / SM-2 algorithm)
- Word creatures (each word is a creature; reviewing feeds it, and proficiency makes it hatch and evolve)
- Daily new-word goal (1–1000 per book per day, default 10; users can keep going after reaching it)
- Daily learning streak (consecutive days + words learned today)
- Multiple choice quiz (4 options, Fisher-Yates randomization)
- Member profile (display name edit, password change that signs out other devices)

### Getting Started

#### Prerequisites

- JDK 21
- PostgreSQL (create database `lingua_mastery`)
- IntelliJ IDEA (recommended)

#### Configuration

1. Create `application-local.yml` under `src/main/resources/` (already in `.gitignore`, never committed):

```yaml
spring:
  datasource:
    password: your_db_password

resend:
  api-key: your_resend_api_key  # Get it from resend.com

jwt:
  secret: your-jwt-secret-at-least-32-characters

app:
  mail:
    from: "LinguaMastery <onboarding@resend.dev>"
```

2. In IntelliJ Run Configuration, set **Active profiles** to `local`

#### Run

```bash
./gradlew bootRun --args='--spring.profiles.active=local'
```

Server runs at `http://localhost:8080`

#### Tests

```bash
./gradlew test
```

Tests use an embedded PostgreSQL, so no database or Docker is needed.

#### Changing tables

Flyway creates and updates the tables at startup. To change a table, update the entity and add the next SQL file in `src/main/resources/db/migration` (for example `V2__add_word_note.sql`); never edit a file that has been released. `MigrationTest` fails if the two don't match.

If you already have a local database, start v1.0.9 on it once before updating to v1.0.10 or later; otherwise startup fails with `missing column`.

### API Endpoints

| Method | Path | Description |
|--------|------|-------------|
| POST   | `/api/auth/register` | Register |
| POST   | `/api/auth/login` | Log in |
| GET    | `/api/auth/verify` | Verify email |
| POST   | `/api/auth/resend-verification` | Resend the verification email |
| POST   | `/api/auth/forgot-password` | Request a password reset |
| POST   | `/api/auth/reset-password` | Reset the password |
| GET    | `/api/books` | List word books |
| POST   | `/api/books` | Create a word book |
| PUT    | `/api/books/{id}` | Update a book's name / language |
| DELETE | `/api/books/{id}` | Delete a word book |
| GET    | `/api/books/builtin` | List the word library (with source and licence links) |
| GET    | `/api/books/builtin/{key}/words` | Preview the first 20 words of a library book |
| POST   | `/api/books/builtin/{key}` | Add a built-in word book |
| GET    | `/api/books/{bookId}/words` | List words |
| POST   | `/api/books/{bookId}/words` | Add a word |
| POST   | `/api/books/{bookId}/words/import` | Import words from CSV |
| PUT    | `/api/words/{wordId}` | Update a word |
| DELETE | `/api/words/{wordId}` | Delete a word |
| DELETE | `/api/words/batch` | Delete several words |
| GET    | `/api/study/{bookId}` | Get flashcards for a session |
| POST   | `/api/study/result` | Submit flashcard results |
| GET    | `/api/quiz/{bookId}` | Get multiple choice questions |
| GET    | `/api/review/stats` | Get the number of reviews due today per book |
| GET    | `/api/review/{bookId}` | Get words for an SRS review (with `keepGoing=false`, no new words after today's goal) |
| POST   | `/api/review/result` | Submit SRS results (updates the schedule) |
| GET    | `/api/stats` | Get learning statistics |
| GET    | `/api/stats/streak` | Get the streak, today's answers and the words learned today |
| GET    | `/api/stats/book/{bookId}` | Get statistics for one book |
| GET    | `/api/profile` | Get the profile (email, display name) |
| PUT    | `/api/profile` | Update the display name |
| PUT    | `/api/profile/password` | Change the password; returns a new token and signs out other sessions |
| POST   | `/api/profile/logout-others` | Sign out other devices; returns a new token |
| PUT    | `/api/profile/daily-goal` | Set the daily new-word goal |

### Roadmap

The order may change. The API, Web and App projects share this roadmap.

**Done**
- Flashcards, multiple choice quiz, spaced repetition, word creatures and their collection
- Word library: Japanese N5 and N4, basic English and TOEIC, 3,002 words in total, all with example sentences and Chinese translations
- Daily new-word goal and learning streak
- Sign-in that extends itself, signing out other devices, password reset
- Backend upgraded to Spring Boot 4, with database changes managed by Flyway

**Next release**
- Japanese for Chinese readers: quiz only the reading of kanji words, plus practice for words whose meaning differs from Chinese (e.g. 手紙 means "letter", 新聞 means "newspaper")

**Later**
- Japanese N3–N1 in the word library
- Import Anki decks (`.apkg`)
- Share your own word books
- Review reminders
- Offline reviews
- Achievement badges
- iPhone App

---

## 更新日誌 / Changelog

### v1.0.10 (2026-12-26)
- 改進：資料表改用 Flyway 管理，每次修改都有紀錄（`src/main/resources/db/migration`）。現有資料不受影響

### v1.0.9 (2026-12-26)
- 安全：升級到 Spring Boot 4.2.1（Spring Framework 7、Spring Security 7、Hibernate 7、Jackson 3），並更新 JWT 套件
- 功能和 API 格式不變，已登入的使用者不用重新登入

### v1.0.8 (2026-12-26)
- 新增：持續使用會自動延長登入，90 天沒使用才需重新登入。回應標頭 `X-New-Token` 會帶新的 token
- 新增：登出其他裝置（`POST /api/profile/logout-others`），不用改密碼
- 修正：同時改密碼和改名稱時，密碼可能被改回舊的
- 安全：同一來源的請求總數、同一帳號的登入失敗次數、寄給同一個信箱的次數都有上限
- 安全：內容和數量有上限（每本 3,000 個單字、約 50 萬字；每個帳號 100 本、20,000 個單字、每天作答 1 萬次）
- 安全：更新第三方套件；Docker 改用一般使用者執行
- 改進：大量作答、匯入大檔案、寄信變慢時，不會影響其他使用者
- 改進：資料表補上索引，首頁、選擇題和刪除單字更快；CSV 引號沒有成對時會提示並停止匯入

### v1.0.7 (2026-12-25)
- 改善：登入維持 30 天，不用每天重新登入

### v1.0.6 (2026-12-25)
- 安全：登入、註冊、寄信的次數限制不再能用編碼過的網址繞過，改密碼也加上次數限制
- 安全：改密碼或重設密碼後，其他地方的登入立即失效（更版後所有人需重新登入一次）
- 安全：限制 JSON 大小、單字與例句長度，密碼最多 72 bytes
- 安全：重設密碼連結在資料庫只存雜湊，改密碼後先前寄出的連結作廢
- 安全：CSV 匯入失敗不再顯示資料庫訊息；格式錯誤的請求回 400／404／405，不再回 500
- 安全：升級 Spring Boot 3.5.16，並更新 Tomcat、Jackson、PostgreSQL 驅動
- 修正：單字本不到 4 個單字時，選擇題打不開

### v1.0.5 (2026-12-25)
- 新增：單字庫加入日文 N4（667 字）與多益核心單字（1,250 字），可先預覽再加入
- 新增：四本單字本的每個單字都有例句和中文翻譯，之前加入的單字本也會補上
- 新增：標明單字來源、作者與授權條款，並附連結（詳見 `src/main/resources/builtin/SOURCES.md`）
- 新增：每日新單字目標（1～1000，預設 10），達標後可繼續背
- 新增：今天背了幾個單字、其中幾個是新學的
- 修正：複習也計入學習次數與正確率（只算更版後的複習）
- 修正：選擇題不再出現兩個意思相同的選項

### v1.0.4 (2026-12-25)
- 新增：內建單字本 — 日文 N5（709 字）與英文基礎（376 字），新用戶驗證 Email 後自動擁有，既有用戶可自行加入（資料來源見 `src/main/resources/builtin/SOURCES.md`）
- 新增：單字養成 — 單字與複習 API 回傳生物狀態（圖案、階段、是否餓了），提交複習結果時回傳餵食前後的變化
- 修正：以台灣時間換日，早上 8 點前練習不再算成前一天
- 修正：登入過期改回 401，App 會導回登入頁，不再顯示空的單字本
- 修正：閃卡與複習單字未回傳熟練度
- 修正：匯入 CSV 時，等級與單字本語言不符的行不匯入並說明原因
- 修正：練習過的單字、含有這些單字的單字本無法刪除（刪除時一併清掉練習紀錄、複習排程與熟練度）
- 安全：忘記密碼、重寄驗證信在寄信失敗時回應一致，避免洩漏 Email 是否已註冊
- 修正：查看他人單字本統計改回 403、不存在改回 400（原本皆為 500）
- 測試：新增整合測試（內嵌 PostgreSQL，`./gradlew test` 不需 Docker）

### v1.0.3 (2026-05-27)
- 新增：每本書獨立統計 API（`GET /api/stats/book/{bookId}`）— 回傳練習次數、準確率、熟練度分布

### v1.0.2 (2026-05-22)
- 修正：範例 CSV 加入 UTF-8 BOM，修正 Windows Excel 開啟中文亂碼

### v1.0.1 (2026-05-22)
- 新增：註冊時要求填入顯示名稱（`RegisterRequest` 加入 `displayName`）
- 修正：重設密碼驗證規則改為 8 碼+英數，與註冊一致

### v1.0.0 (2026-05-22)
- 新增：會員專區 API（`GET/PUT /api/profile`、`PUT /api/profile/password`）
- 新增：`display_name` 欄位至 `users` 資料表（ddl-auto 自動遷移）
- 修正：靜態範例 CSV 下載不再需要登入（`/sample-words-*.csv` 公開存取）

### v0.9.7 (2026-05-22)
- 安全：CORS 限制為前端域名，不再允許萬用字元
- 安全：forgot-password / resend-verification 補上 Rate Limiting
- 安全：RateLimitFilter 改取 X-Forwarded-For 最後一個 IP 防偽造
- 安全：JwtTokenProvider 啟動時驗證 secret 長度（< 32 bytes 拋出例外）
- 修正：StatsService 以 PostgreSQL upsert 解決並發 race condition
- 修正：ReviewService 原生查詢 row cast 改用 (Number).longValue()
- 修正：WordService CSV 匯入解析錯誤改 continue（不再中斷整個匯入）
- 修正：WordService applyRequest 補 trim、deleteWords 補 100 筆上限並快取 User

### v0.9.6 (2026-05-21)
- CSV 匯入新增編碼自動偵測（UTF-8 BOM / Shift-JIS，解決日文 Windows Excel 亂碼問題）
- CSV 匯入新增最大 500 筆上限，超出時回報提示並略過剩餘資料
- CSV 匯入超過 5MB 時回傳友善錯誤訊息（HTTP 413）
- 新增日文 / 英文範例 CSV 靜態下載（`/sample-words-japanese.csv`、`/sample-words-english.csv`）
- 修正 CSV 編碼偵測回傳值 cast 不安全問題

### v0.9.5 (2026-05-21)
- 新增登入 / 註冊 Rate Limiting（登入 5 次/分鐘、註冊 3 次/10 分鐘，依 IP）
- 新增後端密碼強度驗證（至少 8 碼，須含英文字母與數字）

### v0.8.0 (2026-05-19)
- 後端部署至 Render（https://lingua-mastery-api.onrender.com）
- 前端部署至 Vercel（https://lingua-mastery-web.vercel.app）
- 改用 Resend HTTP API 寄信，取代 Gmail SMTP（解決雲端平台封鎖 SMTP 問題）
- Android APK 發布至 GitHub Releases，可直接下載安裝

### v0.7.0 (2026-05-19)
- 新增單字熟練度分級（0 未學習 → 1 學習中 → 2 已熟悉 → 3 已精通）
- 新增 `user_word_status` 資料表，記錄每位使用者對每個單字的熟練度與連續答對次數
- WordResponse 新增 `proficiencyLevel` 欄位
- StudyService / ReviewService 答題後自動更新熟練度
- 修正熟練度升級 bug：避免同一次答題從 level 1 跳到 level 3
- 修正並發 INSERT 衝突：REQUIRES_NEW 確保 retry 在新 transaction 執行

### v0.6.0 (2026-05-19)
- 新增選擇題測驗（`GET /api/quiz/{bookId}`）
- Fisher-Yates 隨機錯誤選項，不足時從其他書補足
- 追蹤 correctIndex 避免重複翻譯時出錯，改用 ThreadLocalRandom

### v0.5.0 (2026-05-19)
- 新增每日學習 Streak 功能（`GET /api/stats/streak`）
- 新增 `daily_records` 資料表，記錄每日學習數量
- StudyService / ReviewService 提交結果後自動記錄當日活動

### v0.4.1 (2026-05-16)
- 修正刪除單字本時外鍵約束錯誤（cascade 依序刪除 study_logs → word_reviews → words）

### v0.4.0 (2026-05-16)
- 新增 CSV 批次匯入單字（`POST /api/books/{bookId}/words/import`）
- 新增單字批次刪除（`DELETE /api/words/batch`）
- 新增重複單字檢查（單筆新增與 CSV 匯入皆適用）

### v0.3.0 (2026-05-15)
- 新增 SRS 間隔重複複習系統（SM-2 演算法）
- 新增單字書編輯功能（重新命名、切換語言）

### v0.2.0
- 新增 Email 驗證、忘記密碼、重設密碼功能

### v0.1.0
- 初始版本：使用者驗證、單字書 CRUD、閃卡測驗、學習統計

---

### v1.0.10 (2026-12-26)
- Improve: database changes are now managed by Flyway, with every change recorded (`src/main/resources/db/migration`). Existing data is not affected

### v1.0.9 (2026-12-26)
- Security: upgraded to Spring Boot 4.2.1 (Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3), with a newer JWT library
- No changes to features or the API format; nobody needs to sign in again

### v1.0.8 (2026-12-26)
- Add: sign-in is extended automatically while in use and only expires after 90 days without use. The `X-New-Token` response header carries the new token
- Add: sign out other devices (`POST /api/profile/logout-others`) without changing the password
- Fix: changing the password and the display name at the same time could bring the old password back
- Security: limits on total requests per source, failed sign-ins per account and emails per address
- Security: size limits (3,000 words and 1.5 MB of text per book; 100 books, 20,000 words and 10,000 answers a day per account)
- Security: updated third-party libraries; the Docker image now runs as a non-root user
- Improve: many answers at once, large imports or slow email delivery no longer affect other users
- Improve: added database indexes, so the home page, quizzes and deleting words are faster; a CSV with an unclosed quote now stops with a clear message

### v1.0.7 (2026-12-25)
- Improved: stay signed in for 30 days instead of signing in every day

### v1.0.6 (2026-12-25)
- Security: the login, registration and email limits can no longer be bypassed with an encoded URL; changing the password is now limited too
- Security: changing or resetting the password signs out every other session immediately (everyone has to sign in once after this release)
- Security: limits on JSON size and on word and example length; passwords can have at most 72 bytes
- Security: password reset links are stored as hashes only, and changing the password cancels links sent earlier
- Security: CSV import errors no longer show database messages; malformed requests return 400/404/405 instead of 500
- Security: upgraded to Spring Boot 3.5.16, with newer Tomcat, Jackson and PostgreSQL driver
- Fixed: the quiz did not open for word books with fewer than 4 words

### v1.0.5 (2026-12-25)
- Add: Japanese N4 (667 words) and TOEIC core words (1,250 words) in the word library, with a preview before adding
- Add: every word in the four library books has an example sentence and a Chinese translation, including books added earlier
- Add: sources, authors and licences are shown with links (see `src/main/resources/builtin/SOURCES.md`)
- Add: daily new-word goal (1–1000, default 10); users can keep going after reaching it
- Add: number of words practised today and how many were new
- Fixed: reviews now count towards total answers and accuracy (only reviews made after this release)
- Fixed: quiz options no longer include two answers with the same meaning

### v1.0.4 (2026-12-25)
- Add: built-in word books — Japanese N5 (709 words) and basic English (376 words); new users get both after verifying their email, existing users can add them (sources: `src/main/resources/builtin/SOURCES.md`)
- Add: word creatures — word and review APIs return creature state (emoji, stage, hungry); submitting a review returns the state before and after feeding
- Fixed: days now change at midnight Taiwan time, so practising before 8 a.m. no longer counts towards the previous day
- Fixed: an expired login now returns 401, so the app goes to the login page instead of showing no word books
- Fixed: study and review words did not include proficiency
- Fixed: CSV rows whose level does not match the book language are rejected with a reason
- Fixed: words that had been practised, and word books containing them, could not be deleted (study logs, review schedules and proficiency are now removed with them)
- Security: forgot-password and resend-verification return the same response when mail delivery fails, so they no longer reveal whether an email is registered
- Fixed: book stats return 403 for another user's book and 400 for a missing book (both were 500)
- Tests: added integration tests using embedded PostgreSQL (`./gradlew test`, no Docker required)

### v1.0.3 (2026-05-27)
- Add: Per-book statistics API (`GET /api/stats/book/{bookId}`) — returns study count, accuracy, proficiency distribution

### v1.0.2 (2026-05-22)
- Fix: Added UTF-8 BOM to sample CSV files — fixes garbled Chinese when opened in Windows Excel

### v1.0.1 (2026-05-22)
- Add: Display name required at registration
- Fix: Reset password validation now matches registration (8+ chars, letters + numbers)

### v1.0.0 (2026-05-22)
- Add: Member profile API (GET/PUT /api/profile, PUT /api/profile/password)
- Add: `display_name` column on `users` table (auto-migrated via ddl-auto)
- Fix: Sample CSV files now publicly accessible without login

### v0.9.7 (2026-05-22)
- Security: CORS locked to frontend domain, wildcard removed
- Security: Rate limiting added to forgot-password and resend-verification endpoints
- Security: RateLimitFilter uses last IP in X-Forwarded-For to prevent header spoofing
- Security: JwtTokenProvider validates secret length at startup (throws if < 32 bytes)
- Fix: StatsService uses PostgreSQL upsert to resolve concurrent race condition
- Fix: ReviewService native query row cast changed to (Number).longValue()
- Fix: WordService CSV import parse errors now use continue instead of break
- Fix: WordService applyRequest trims inputs; deleteWords enforces 100-item limit and caches User

### v0.9.6 (2026-05-21)
- CSV import: auto charset detection (UTF-8 BOM / Shift-JIS, fixes Japanese Windows Excel encoding)
- CSV import: 500 row limit with graceful truncation message
- CSV import: 5MB file size limit with HTTP 413 error response
- Added sample CSV static files (`/sample-words-japanese.csv`, `/sample-words-english.csv`)
- Fixed unsafe cast in CSV charset detection helper

### v0.9.5 (2026-05-21)
- Added rate limiting (login: 5/min, register: 3/10min per IP)
- Added backend password strength validation (min 8 chars, letters + numbers)

### v0.8.0 (2026-05-19)
- Deployed backend to Render (https://lingua-mastery-api.onrender.com)
- Deployed frontend to Vercel (https://lingua-mastery-web.vercel.app)
- Replaced Gmail SMTP with Resend HTTP API (resolves cloud platform SMTP blocking)
- Published Android APK to GitHub Releases for direct download

### v0.7.0 (2026-05-19)
- Added word proficiency levels (0 not learned → 1 learning → 2 familiar → 3 mastered)
- Added `user_word_status` table to track per-user proficiency and correct answer streaks
- Added `proficiencyLevel` field to WordResponse
- StudyService / ReviewService now update proficiency after each answer
- Fixed proficiency level-skip bug (prevented level 1 → level 3 in a single answer)
- Fixed concurrent INSERT race condition using REQUIRES_NEW transaction on retry

### v0.6.0 (2026-05-19)
- Added multiple choice quiz (`GET /api/quiz/{bookId}`)
- Fisher-Yates randomization for wrong options with cross-book fallback
- Fixed correctIndex tracking to handle duplicate translations, switched to ThreadLocalRandom

### v0.5.0 (2026-05-19)
- Added daily learning streak (`GET /api/stats/streak`)
- Added `daily_records` table to track daily study counts
- StudyService / ReviewService now record daily activity after each submission

### v0.4.1 (2026-05-16)
- Fixed foreign key constraint error when deleting vocabulary books (cascade: study_logs → word_reviews → words)

### v0.4.0 (2026-05-16)
- Added CSV batch word import (`POST /api/books/{bookId}/words/import`)
- Added batch word deletion (`DELETE /api/words/batch`)
- Added duplicate word check (single add & CSV import)

### v0.3.0 (2026-05-15)
- Added SRS spaced repetition system (SM-2 algorithm)
- Added vocabulary book edit (rename & language switch)

### v0.2.0
- Added email verification, forgot password, password reset

### v0.1.0
- Initial release: auth, vocabulary book CRUD, flashcard study, learning statistics
