<p align="center">
  <img src="src/main/resources/icon.png" alt="EditLocale Icon" width="128" height="128">
</p>

<h1 align="center">EditLocale</h1>

<p align="center">
  Minecraft 1.21.1 (NeoForge) 向け クライアント専用インゲーム翻訳・言語編集 MOD
</p>

インベントリや JEI などの GUI 上でアイテム・ツールチップにカーソルを合わせてキー（初期値 `T`）を押すだけで、翻訳の閲覧・手動編集・API 自動翻訳・リアルタイムプレビュー・即時反映を行えるクライアント専用 MOD です。リソースパックのリロードなしで即座に表示が切り替わり、編集した訳語は標準形式のリソースパック ZIP として出力・共有できます。

---

## 主な機能

- **リロード不要の即時反映**: `ClientLanguageMixin` により、`config/editlocale/overrides/<lang>.json` の上書き訳語をリアルタイムでゲーム内表示へ反映します。
- **インベントリ・JEI 上のインライン翻訳・編集**: バニラ／MOD インベントリだけでなく、**JEI（アイテムリスト・レシピ画面・ブックマーク）**や各種 MOD GUI のツールチップ、さらに **`Shift` 押下で展開される詳細ツールチップ**にも対応しています。
  - ホットキー（初期値 `T`、詳細ツールチップ表示中は `Shift + T` でも可）を押すと、画面を切り替えずにアイテム横に編集オーバーレイ（`InlineTranslationOverlay`）が開きます。
  - **複数キーのドロップダウン編集**: ツールチップ内にアイテム名以外の翻訳キーが含まれる場合、ドロップダウンから対象キーを選択してまとめて編集・一括保存できます（全翻訳済み＝緑矢印／未翻訳あり＝オレンジ矢印、展開リスト右側に翻訳済み＝緑バー／未翻訳＝オレンジバーを表示）。
  - **リアルタイム・ツールチッププレビュー**: オーバーレイ横の別枠に、保存前の入力内容を反映した本物そのままのツールチップ（色コード・スタイル・`%s` 展開・改行）をリアルタイム表示できます（右上の `P` ボタンで ON/OFF 切替）。
  - **長文自動改行・移動・リサイズ**: テキストボックスは長文に合わせて自動で折り返し・高さ拡張され、パネル自体はドラッグ移動や外周エッジドラッグによるリサイズに対応しています。
  - **未登録キーの自動翻訳＆インジケータ**: 未登録キーを開いた直後に自動で API 翻訳を開始し、ローディングバーとアニメーション表示で翻訳中であることを知らせます。
- **3 種類の翻訳 API に対応**:
  - **MyMemory API**（デフォルト・API キー不要）
  - **Gemini API**（Interactions API `/v1beta/interactions`、標準モデル `gemma-4-26b-a4b-it`）
  - **OpenAI 互換 API**（OpenAI 公式やローカル LLM 等の `/chat/completions` エンドポイント）
- **ゲーム内設定画面**: NeoForge の Mods 一覧の「Config」ボタン、またはオーバーレイ右上の `⚙` ボタンから `EditLocaleConfigScreen` を開いて API 設定やパック管理を行えます。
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

### 1. アイテム・ツールチップの翻訳・編集
1. インベントリ、チェスト、JEI 画面などで翻訳・編集したいアイテムやツールチップにマウスカーソルを合わせます（`Shift` で詳細ツールチップが出る MOD アイテムは `Shift` を押したまま操作できます）。
2. ホットキー **`T`**（キー設定のカテゴリ `EditLocale` →「カーソル上のアイテムを翻訳・編集」で変更可能、`Shift + T` にも対応）を押します。
3. 画面を開いたまま、アイテム横にインライン編集オーバーレイとプレビュー別枠が開きます。
   - **メイン項目（アイテム名）**: 英語原文の下にあるテキストボックスで編集できます。右側の **`翻訳`** で API 翻訳、**`リセット`** で上書き解除できます。
   - **サブ項目（ツールチップ内のその他キー）**: 2 件目以降の翻訳キーがある場合はドロップダウンが表示されます。クリックで展開し、右側の色バー（緑＝翻訳済み／オレンジ＝未翻訳）を目印に対象キーを選んで編集できます（`Tab` でメイン／サブ入力欄のフォーカス切替可）。
   - **保存 / `Enter`**: 編集した全キーを一括保存し、リロードなしで即座にゲーム内へ反映します（テキスト内改行は `Shift + Enter`）。
   - **右上ボタン**: **`P`**（プレビュー ON/OFF）・**`⚙`**（設定画面を開く）・**`×`**（閉じる）。
   - **移動・リサイズ**: パネル内の空き領域を左ドラッグで移動、外周 4 辺・四隅の境界を左ドラッグでリサイズできます。

※ クリエイティブ検索欄・JEI 検索欄などテキスト入力ボックスにフォーカスがある間は、ホットキーは発動しません。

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
