# 第三方组件声明 / Third-Party Notices / サードパーティ通知

---

## 中文

本软件 **Frontend Killer** 自身代码以 MIT 许可证发布。本软件内置的 [EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) 运行时为第三方开源组件（GNU GPL v3），以官方发行版原样聚合分发；此外在可选功能中以独立进程调用 `chdman`、`ffmpeg`。EmulatorJS 的核心（Core）、BIOS 与 ROM 文件不随本软件分发。

### chdman（MAME tools）

生成 CHD 格式镜像时，本软件通过**独立进程**调用 `chdman`。`chdman` 是 [MAME](https://www.mamedev.org) 项目的组成部分：

| 项目 | 内容 |
|---|---|
| 组件 | chdman（MAME tools） |
| 许可证 | GNU General Public License v2 或更高版本（GPL-2.0-or-later） |
| 调用方式 | 独立子进程 + 命令行参数，不链接、不修改其源码 |
| 与本软件的关系 | 仅为聚合分发，不构成衍生作品 |

**源码获取**

- MAME 官方仓库：https://github.com/mamedev/mame
- Debian 打包源码：https://sources.debian.org/src/mame/

**许可证文本**

- Docker / Linux：随包保留在 `/usr/share/doc/mame-tools/copyright`
- Windows：见本文件附录，或 MAME 仓库中的 `docs/legal/GPL-2.0`

### ffmpeg

把 APE / FLAC 音轨还原为 WAV 时，本软件同样以**独立进程**调用 `ffmpeg`。`ffmpeg` 是 [FFmpeg](https://ffmpeg.org) 项目的产物：

| 项目 | 内容 |
|---|---|
| 组件 | ffmpeg |
| 许可证 | GNU Lesser General Public License v2.1 或更高版本（LGPL-2.1-or-later，官方默认构建）；若使用 GPL 构建则为 GPL-2.0-or-later |
| 调用方式 | 独立子进程 + 命令行参数，不链接、不修改其源码 |
| 与本软件的关系 | 仅为聚合分发，不构成衍生作品 |

**源码获取**

- 官方站点：https://ffmpeg.org
- 源码仓库：https://github.com/FFmpeg/FFmpeg
- Windows 构建：https://www.gyan.dev/ffmpeg/builds/、https://github.com/BtbN/FFmpeg-Builds/releases

**许可证文本**

- Docker / Linux：随包保留在 `/usr/share/doc/ffmpeg/copyright`
- Windows：随 ffmpeg 发行包附带的 `LICENSE` / `COPYING.*` 文件

**商标声明**

MAME 是 Gregory Ember 的注册商标。使用该名称、标识或文字商标需要获得商标持有者的许可。本软件与 MAME 项目无隶属关系，也未获得其背书。

### EmulatorJS（网页运行核心运行时）

游戏模式的网页游玩功能使用 [EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) 提供的浏览器端模拟器运行时：

| 项目 | 内容 |
|---|---|
| 组件 | EmulatorJS v4.2.3 运行时（`loader.js`、`emulator.min.js`、`emulator.min.css`、`compression/`、`localization/` 等） |
| 许可证 | GNU General Public License v3（GPL-3.0） |
| 分发方式 | 取自官方 Release 资产 `4.2.3.7z`，原样聚合内置于 `src/main/resources/static/emulatorjs/`，未修改其源码，亦未与服务器代码链接 |
| 与本软件的关系 | 仅为聚合分发，不构成衍生作品 |
| 不包含的内容 | 模拟器核心（Core）、BIOS / 固件文件与 ROM 均不随本软件分发，由用户自行提供并导入 |

**源码获取**

- EmulatorJS 官方仓库：https://github.com/EmulatorJS/EmulatorJS
- 版本发布页：https://github.com/EmulatorJS/EmulatorJS/releases

**许可证文本**

- 随运行时保留在内置目录：`src/main/resources/static/emulatorjs/LICENSE`（GNU GPL v3 全文）
- 正本：https://www.gnu.org/licenses/gpl-3.0.txt

---

## English

The **Frontend Killer** codebase itself is released under the MIT License. The bundled [EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) runtime is a third-party open-source component (GNU GPL v3) redistributed unmodified from its official release as mere aggregation; optional features also invoke `chdman` and `ffmpeg` as separate processes. EmulatorJS cores, BIOS and ROM files are not distributed with this software.

### chdman (MAME tools)

To generate CHD disc images, this software invokes `chdman` as a **separate process**. `chdman` is part of the [MAME](https://www.mamedev.org) project:

| Item | Detail |
|---|---|
| Component | chdman (MAME tools) |
| License | GNU General Public License v2 or later (GPL-2.0-or-later) |
| Invocation | Separate subprocess with command-line arguments; not linked, source unmodified |
| Relationship | Mere aggregation only; not a derivative work |

**Source code**

- MAME repository: https://github.com/mamedev/mame
- Debian package source: https://sources.debian.org/src/mame/

**License text**

- Docker / Linux: retained at `/usr/share/doc/mame-tools/copyright`
- Windows: see the appendix of this file, or `docs/legal/GPL-2.0` in the MAME repository.

### ffmpeg

To unpack APE / FLAC audio tracks back to WAV, this software likewise invokes `ffmpeg` as a **separate process**. `ffmpeg` is a product of the [FFmpeg](https://ffmpeg.org) project:

| Item | Detail |
|---|---|
| Component | ffmpeg |
| License | GNU Lesser General Public License v2.1 or later (LGPL-2.1-or-later, default official builds); GPL-2.0-or-later if a GPL build is used |
| Invocation | Separate subprocess with command-line arguments; not linked, source unmodified |
| Relationship | Mere aggregation only; not a derivative work |

**Source code**

- Project site: https://ffmpeg.org
- Source repository: https://github.com/FFmpeg/FFmpeg
- Windows builds: https://www.gyan.dev/ffmpeg/builds/, https://github.com/BtbN/FFmpeg-Builds/releases

**License text**

- Docker / Linux: retained at `/usr/share/doc/ffmpeg/copyright`
- Windows: the `LICENSE` / `COPYING.*` files shipped with the ffmpeg distribution

**Trademark**

MAME is a registered trademark of Gregory Ember. Permission is required to use the "MAME" name, logo, or wordmark. This software is not affiliated with, or endorsed by, the MAME project.

### EmulatorJS (browser-side emulator runtime)

The in-browser play feature of Game Mode uses the [EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) runtime:

| Item | Detail |
|---|---|
| Component | EmulatorJS v4.2.3 runtime (`loader.js`, `emulator.min.js`, `emulator.min.css`, `compression/`, `localization/`, etc.) |
| License | GNU General Public License v3 (GPL-3.0) |
| Distribution | Taken from the official `4.2.3.7z` release asset and bundled unmodified under `src/main/resources/static/emulatorjs/`; source unmodified and not linked with the server code |
| Relationship | Mere aggregation only; not a derivative work |
| Not included | Emulator cores, BIOS / firmware files and ROMs are not shipped with this software; users supply and import their own |

**Source code**

- EmulatorJS repository: https://github.com/EmulatorJS/EmulatorJS
- Releases: https://github.com/EmulatorJS/EmulatorJS/releases

**License text**

- Retained with the runtime at `src/main/resources/static/emulatorjs/LICENSE` (full GNU GPL v3 text)
- Canonical text: https://www.gnu.org/licenses/gpl-3.0.txt

---

## 日本語

本ソフト **Frontend Killer** の自前コードは MIT ライセンスで公開されています。同梱の [EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) ランタイムはサードパーティのオープンソースコンポーネント（GNU GPL v3）であり、公式リリースを改変せず単なる集約として同梱しています。また、任意機能では `chdman` と `ffmpeg` を別プロセスとして呼び出します。EmulatorJS のコア（Core）、BIOS、ROM ファイルは本ソフトに含まれません。

### chdman（MAME tools）

CHD 形式のディスクイメージを生成する際、本ソフトは**別プロセス**として `chdman` を呼び出します。`chdman` は [MAME](https://www.mamedev.org) プロジェクトの一部です。

| 項目 | 内容 |
|---|---|
| コンポーネント | chdman（MAME tools） |
| ライセンス | GNU General Public License v2 以降（GPL-2.0-or-later） |
| 呼び出し方法 | 独立したサブプロセスとコマンドライン引数。リンクせず、ソースも改変しません |
| 本ソフトとの関係 | 単なる集約配布であり、派生著作物を構成しません |

**ソースコード**

- MAME 公式リポジトリ：https://github.com/mamedev/mame
- Debian パッケージのソース：https://sources.debian.org/src/mame/

**ライセンス文**

- Docker / Linux：`/usr/share/doc/mame-tools/copyright` に保持されます
- Windows：本ファイルの付録、または MAME リポジトリの `docs/legal/GPL-2.0` を参照してください。

### ffmpeg

APE / FLAC 音声トラックを WAV に戻す際も、本ソフトは**別プロセス**として `ffmpeg` を呼び出します。`ffmpeg` は [FFmpeg](https://ffmpeg.org) プロジェクトの成果物です。

| 項目 | 内容 |
|---|---|
| コンポーネント | ffmpeg |
| ライセンス | GNU Lesser General Public License v2.1 以降（LGPL-2.1-or-later、公式の既定ビルド）。GPL ビルドを使用する場合は GPL-2.0-or-later |
| 呼び出し方法 | 独立したサブプロセスとコマンドライン引数。リンクせず、ソースも改変しません |
| 本ソフトとの関係 | 単なる集約配布であり、派生著作物を構成しません |

**ソースコード**

- 公式サイト：https://ffmpeg.org
- ソースリポジトリ：https://github.com/FFmpeg/FFmpeg
- Windows ビルド：https://www.gyan.dev/ffmpeg/builds/ 、https://github.com/BtbN/FFmpeg-Builds/releases

**ライセンス文**

- Docker / Linux：`/usr/share/doc/ffmpeg/copyright` に保持されます
- Windows：ffmpeg 配布物に付属する `LICENSE` / `COPYING.*` ファイル

**商標**

MAME は Gregory Ember の登録商標です。「MAME」の名称、ロゴ、ワードマークの使用には商標権者の許可が必要です。本ソフトは MAME プロジェクトと提携しておらず、承認も受けていません。

### EmulatorJS（ブラウザ実行用エミュレータランタイム）

ゲームモードのブラウザプレイ機能は、[EmulatorJS](https://github.com/EmulatorJS/EmulatorJS) のランタイムを使用します：

| 項目 | 内容 |
|---|---|
| コンポーネント | EmulatorJS v4.2.3 ランタイム（`loader.js`、`emulator.min.js`、`emulator.min.css`、`compression/`、`localization/` など） |
| ライセンス | GNU General Public License v3（GPL-3.0） |
| 配布方法 | 公式リリースアセット `4.2.3.7z` をそのまま `src/main/resources/static/emulatorjs/` に同梱。ソースは改変せず、サーバーコードともリンクしません |
| 本ソフトとの関係 | 単なる集約配布であり、派生著作物を構成しません |
| 含まれないもの | エミュレータコア（Core）、BIOS / ファームウェア、ROM は本ソフトに含まれず、ユーザーが自ら用意してインポートします |

**ソースコード**

- EmulatorJS 公式リポジトリ：https://github.com/EmulatorJS/EmulatorJS
- リリース一覧：https://github.com/EmulatorJS/EmulatorJS/releases

**ライセンス文**

- ランタイムとともに同梱：`src/main/resources/static/emulatorjs/LICENSE`（GNU GPL v3 全文）
- 正規テキスト：https://www.gnu.org/licenses/gpl-3.0.txt

---

## 附录：使用场景说明 / Appendix: Usage note / 付録：利用について

CHD 是可选格式，与 CSO、ISO 等格式并列，由用户在副本设置中自行勾选。用户不启用 CHD 时不依赖 `chdman`，本软件完全可独立运行。APE / FLAC 音轨还原同样只在源镜像带有这类音轨时发生。

游戏模式的网页游玩运行时（EmulatorJS）已内置于程序，模拟器核心（Core）与 BIOS 需由用户自行准备：在「游戏模式 → 设置」中点击「导入核心（Core）」，按规范命名（`{core}[-thread][-legacy]-wasm.data` 与 `reports/{core}.json`）自动归档到 `data/webplayer/cores/`。未导入核心仅影响游戏模式的网页游玩，不影响整理模式及其他功能。

**存放位置**：Windows / JAR 部署可把 `chdman.exe`、`ffmpeg.exe` 放在程序目录下的 `tools/` 或 `data/tools/`；Docker 部署放在宿主机的 `./data/tools/`（容器内 `/data/tools/`）。也可以在「工具箱 → ROM 副本 → 外部工具」里直接指定路径，或设置 `CHDMAN` / `FFMPEG` 环境变量。

CHD is an optional format listed alongside CSO and ISO, selected by the user in variant settings. Without CHD enabled, this software does not depend on `chdman` and runs fully standalone. APE / FLAC track extraction likewise only happens when the source image actually carries those tracks.

The Game Mode web play runtime (EmulatorJS) is bundled with the program, while emulator cores and BIOS files must be prepared by the user: open Game Mode → Settings and use 'Import Cores (Core)' to archive files with canonical names (`{core}[-thread][-legacy]-wasm.data` and `reports/{core}.json`) into `data/webplayer/cores/`. Missing cores only affect web playback in Game Mode, not organizing mode or other features.

**Where to put them**: for Windows / JAR deployments, drop `chdman.exe` and `ffmpeg.exe` into `tools/` or `data/tools/` next to the program; for Docker, into `./data/tools/` on the host (that is `/data/tools/` inside the container). You can also set the path in the toolbox (ROM variants → External tools), or use the `CHDMAN` / `FFMPEG` environment variables.

CHD はオプション形式であり、CSO や ISO などと並んで、ユーザーがバリアント設定で任意に選択します。CHD を有効にしない場合、本ソフトは `chdman` に依存せず、単独で動作します。APE / FLAC 音声トラックの変換も、元イメージに該当トラックがある場合に限られます。

ゲームモードのウェブプレイ用ランタイム（EmulatorJS）はプログラムに同梱されていますが、エミュレータコア（Core）と BIOS はユーザーが用意する必要があります。ゲームモード → 設定 の「コア（Core）をインポート」から、規定の命名規則（`{core}[-thread][-legacy]-wasm.data` と `reports/{core}.json`）に従ったファイルを `data/webplayer/cores/` に自動アーカイブします。コアをインポートしなくても、整理モードやその他の機能には影響しません。

**配置場所**：Windows / JAR 版では `chdman.exe` と `ffmpeg.exe` をプログラム直下の `tools/` または `data/tools/` に、Docker 版ではホスト側の `./data/tools/`（コンテナ内 `/data/tools/`）に置きます。ツールボックス（ROM バリアント → 外部ツール）でパスを直接指定するか、`CHDMAN` / `FFMPEG` 環境変数を使う方法もあります。
