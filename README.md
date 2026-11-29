<p align="center">
  <img src="src/main/resources/icon.png" alt="EditLocale Icon" width="128" height="128">
</p>

<h1 align="center">EditLocale</h1>

<p align="center">
  Minecraft 1.21.1 (NeoForge) 向け クライアント専用インゲーム翻訳・言語編集 MOD
</p>

インベントリやコンテナ GUI 上でアイテムにカーソルを合わせてキー（初期値 `T`）を押すだけで、翻訳の閲覧・手動編集・API 自動翻訳・即時反映を行えるクライアント専用 MOD です。リソースパックのリロードなしで即座に表示が切り替わり、編集した訳語は標準形式のリソースパック ZIP として出力・共有できます。

---

## 主な機能

- **リロード不要の即時反映**: `ClientLanguageMixin` により、`config/editlocale/overrides/<lang>.json` の上書き訳語をリアルタイムでゲーム内表示へ反映します。
- **インベントリ上のインライン翻訳・編集**: インベントリやチェスト等のコンテナ画面を開いたまま、アイテムにカーソルを合わせてホットキー（初期値 `T`）を押すだけで翻訳・編集できます。
  - **未登録キー**: 編集オーバーレイを開かずにバックグラウンドでそのまま API 翻訳を実行し、取得した訳語を自動保存・即時反映します（API エラー発生時のみインライン編集オーバーレイが開きます）。
  - **登録済みキー**: アイテム横にツールチップ風のインライン編集オーバーレイ（`InlineTranslationOverlay`）が開き、原文キーの下に並列配置されたテキストボックスと操作ボタン（保存 / API / リセット / ⚙）でそのまま編集できます。
- **3 種類の翻訳 API に対応**:
  - **MyMemory API**（デフォルト・API キー不要）
  - **Gemini API**（Interactions API `/v1beta/interactions`、標準モデル `gemma-4-26b-a4b-it`）
  - **OpenAI 互換 API**（OpenAI 公式やローカル LLM 等の `/chat/completions` エンドポイント）
- **ゲーム内設定画面**: NeoForge の Mods 一覧の「Config」ボタン、またはインライン編集オーバーレイ右上の `⚙` ボタンから `EditLocaleConfigScreen` を開いて API 設定やパック管理を行えます。
- **リソースパック管理（読込・出力）**:
  - **エクスポート**: 現在選択中の言語の編集済み訳語を、`pack_format: 34` 準拠・namespace 別（`assets/<namespace>/lang/<lang>.json`）の ZIP として `resourcepacks/EditLocale_<lang>.zip` に出力します。
  - **インポート**: `resourcepacks/` フォルダ内の ZIP または展開済みフォルダから `assets/*/lang/<lang>.json` を読み込み、オーバーレイへ統合します（競合時の「上書き / 既存維持」切替に対応）。

---

## 動作環境

| 項目 | 要件 |
| :--- | :--- |
| Minecraft | `1.21.1` |
| Mod Loader | NeoForge `21.1.x`（開発・ビルド基準: `21.1.268`） |
| Java | Java 21 |
| 動作サイド | **クライアント専用**（サーバーへの導入は不要） |

---

## 使い方

### 1. アイテムの翻訳・編集
1. インベントリやチェストなどのコンテナ画面を開き、翻訳・編集したいアイテムにマウスカーソルを合わせます。
2. ホットキー **`T`**（キー設定のカテゴリ `EditLocale` →「カーソル上のアイテムを翻訳・編集」で変更可能）を押します。
   - **未登録キーの場合**: オーバーレイは開かず、バックグラウンドで設定済みの翻訳 API に問い合わせて自動で保存・即時反映します。API エラーが発生した場合のみ、エラー内容を表示したインライン編集オーバーレイが開きます。
   - **登録済みキーの場合**: インベントリ画面を閉じずに、アイテム横にツールチップ風のインライン編集オーバーレイが開きます。原文キーの下に並んだテキストボックスとボタンから以下の操作を行えます。
     - **保存 / `Enter`**: 入力した訳語を保存し、リロードなしで即座にゲーム内へ反映します。
     - **API**: 現在の原文（`en_us`）をもとに API で再翻訳します。
     - **リセット**: EditLocale による上書きを削除し、元の言語ファイル表記へ戻します。
     - **右上 `⚙` ボタン**: EditLocale の設定画面を開きます。
     - **`Esc` またはオーバーレイ外クリック**: インベントリを開いたまま編集オーバーレイだけを閉じます。

※ クリエイティブ検索欄などテキスト入力ボックスにフォーカスがある間は、ホットキーは発動しません。

### 2. 翻訳 API 設定
Mods 一覧の Config ボタン、またはオーバーレイ右上の `⚙` から設定画面を開き、翻訳エンジンを選択します。

| エンジン | 識別値 (`translationEngine`) | APIキー | デフォルト設定・備考 |
| :--- | :--- | :--- | :--- |
| **MyMemory**（初期値） | `MYMEMORY` | 不要 | `https://api.mymemory.translated.net/get` を使用。任意のメールアドレスを設定すると無料上限が 5,000 文字/日 → 50,000 文字/日 に拡大します。 |
| **Gemini** | `GEMINI` | 必要 | Google AI Studio で発行した API キーを使用。Interactions API（`https://generativelanguage.googleapis.com/v1beta/interactions`）へ送信。初期モデル: `gemma-4-26b-a4b-it`（`store: false`）。 |
| **OpenAI 互換** | `OPENAI_COMPATIBLE` | 環境による | デフォルト Base URL: `https://api.openai.com/v1`、初期モデル: `gpt-4o-mini`。末尾 `/chat/completions` へ送信します（ローカル LLM 等でキー不要の場合は空欄可）。 |

- **対象言語 (`targetLanguage`)**: 初期値は `auto`（Minecraft で選択中の言語コードに追従）。任意の言語コード（例: `ja_jp`）を明示指定することも可能です。
- **システムプロンプト (`systemPrompt`)**: Gemini / OpenAI 互換 API 送信時の指示文をカスタマイズできます。

### 3. リソースパックの読み込み・出力
設定画面下部のボタンから操作します。

- **パック読込... (`ResourcePackImportScreen`)**: `resourcepacks/` 内の ZIP / フォルダを一覧表示します。競合時の動作（「インポート側で上書き」または「既存の訳語を維持」）を選択し、対象パックをクリックして現在言語の `assets/*/lang/<lang>.json` を読み込みます。
- **パック出力**: 現在言語の編集済み訳語を `resourcepacks/EditLocale_<lang>.zip` に出力します（`pack_format: 34`）。
- **フォルダ開く**: Minecraft の `resourcepacks/` フォルダを OS のファイラーで開きます。

---

## 保存ファイル・設定ファイル一覧

| パス | 内容 |
| :--- | :--- |
| `config/editlocale-client.toml` | 翻訳エンジン・対象言語・API キー・モデル・システムプロンプト等のクライアント設定 |
| `config/editlocale/overrides/<lang>.json` | 言語ごとの上書き訳語データ（キー昇順の UTF-8 JSON） |
| `resourcepacks/EditLocale_<lang>.zip` | 「パック出力」で生成される標準形式のリソースパック ZIP |

---

## ビルド手順

Java 21 がインストールされた環境で、リポジトリルートから以下を実行します。

```bash
# クライアント起動（開発・動作確認）
./gradlew runClient

# MOD JAR のビルド（build/libs/editlocale-<version>.jar に出力）
./gradlew build
```

Windows 環境では `./gradlew` の代わりに `gradlew.bat` を使用してください。

---

## ライセンス・免責事項

- **ライセンス**: [MIT License](LICENSE)
- **免責事項**: 本 MOD は非公式の Minecraft MOD であり、Mojang AB および Microsoft とは一切関係がなく、承認・提携されたものではありません（NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.）。
