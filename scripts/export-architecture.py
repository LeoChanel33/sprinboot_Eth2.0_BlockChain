"""Export the repository architecture as SVG and PNG using local Chrome/Edge.

Run from any directory: python scripts/export-architecture.py
Uses Python's standard library only; does not start application services.
"""

from __future__ import annotations

import html
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
WIDTH, HEIGHT = 3600, 2820
INK = "#172b45"
MUTED = "#50647d"
BLUE = "#2563a6"
TEAL = "#087f82"
PURPLE = "#7755ae"
ORANGE = "#aa6823"
parts: list[str] = []
text_boxes: list[tuple[float, float, str]] = []


def rect(x, y, w, h, fill="#ffffff", stroke="#d8e2ed", radius=22, dash=False):
    dashed = ' stroke-dasharray="10 8"' if dash else ""
    parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{radius}" fill="{fill}" stroke="{stroke}" stroke-width="2"{dashed}/>')


def text(x, y, value, size=26, color=INK, weight=400, anchor="start"):
    text_boxes.append((x, y, value))
    parts.append(f'<text x="{x}" y="{y}" font-size="{size}" fill="{color}" font-weight="{weight}" text-anchor="{anchor}">{html.escape(value)}</text>')


def lines(x, y, values, size=25, step=41, color=MUTED):
    for index, value in enumerate(values):
        text(x, y + index * step, value, size, color)


def card(x, y, w, h, title, body, color=BLUE, tag=None, size=25):
    rect(x, y, w, h)
    parts.append(f'<path d="M {x+22} {y+2} H {x+w-22}" stroke="{color}" stroke-width="5"/>')
    text(x + 28, y + 52, title, 30, color, 700)
    if tag:
        text(x + w - 26, y + 49, tag, 20, MUTED, 600, "end")
    lines(x + 28, y + 101, body, size)


def arrow(points, color="#788da6", dashed=False, both=False, label=None, label_at=None):
    path = "M " + " L ".join(f"{x} {y}" for x, y in points)
    dash = ' stroke-dasharray="10 8"' if dashed else ""
    start = f' marker-start="url(#start-{color[1:]})"' if both else ""
    parts.append(f'<path d="{path}" fill="none" stroke="{color}" stroke-width="3" stroke-linejoin="round"{dash}{start} marker-end="url(#end-{color[1:]})"/>')
    if label:
        x, y = label_at
        # White backing keeps labels legible over nearby connectors.
        estimate = sum(23 if ord(c) > 255 else 12 for c in label)
        rect(x - 10, y - 26, estimate + 20, 36, "#f5f8fc", "none", 6)
        text(x, y, label, 22, color, 600)


def build_svg():
    parts.append(f'<svg xmlns="http://www.w3.org/2000/svg" width="{WIDTH}" height="{HEIGHT}" viewBox="0 0 {WIDTH} {HEIGHT}" role="img" aria-labelledby="title desc">')
    parts.append('<title id="title">ETH 2.0 平台完整系統架構</title><desc id="desc">依現有 Nuxt 與 Spring Boot 原始碼繪製，包含前端、REST、聊天、Agent、RAG、資料儲存與兩個私有 PoS 節點。</desc>')
    parts.append('<defs>')
    for color in ["#788da6", BLUE, TEAL, PURPLE, ORANGE]:
        key = color[1:]
        parts.append(f'<marker id="end-{key}" markerWidth="10" markerHeight="10" refX="8" refY="4" orient="auto" markerUnits="userSpaceOnUse"><path d="M0,0 L9,4 L0,8" fill="none" stroke="{color}" stroke-width="2"/></marker>')
        parts.append(f'<marker id="start-{key}" markerWidth="10" markerHeight="10" refX="1" refY="4" orient="auto" markerUnits="userSpaceOnUse"><path d="M9,0 L0,4 L9,8" fill="none" stroke="{color}" stroke-width="2"/></marker>')
    parts.append('</defs><g font-family="Microsoft JhengHei, Noto Sans TC, sans-serif">')
    rect(0, 0, WIDTH, HEIGHT, "#f5f8fc", "none", 0)
    rect(65, 64, 3470, 188, "#132b47", "none", 28)
    text(108, 133, "ETH 2.0 平台｜完整系統架構", 51, "#ffffff", 700)
    text(110, 197, "Nuxt / Vue  →  Spring Boot  →  AI · RAG · MySQL · Redis · Private PoS", 29, "#ccddf0")
    text(3490, 126, "原始碼與設定快照", 25, "#ccddf0", 600, "end")
    text(3490, 176, "2026-12-21  ·  3600 × 2820", 23, "#ccddf0", 400, "end")

    # Four lanes; the middle two belong to the same Java application.
    rect(65, 280, 810, 2035, "#edf4fc", "#cedef1")
    rect(960, 280, 1695, 2035, "#f0f7f7", "#c5dfe0")
    rect(2740, 280, 795, 2035, "#f5f0fc", "#ded1ee")
    text(95, 337, "01  前端與瀏覽器", 33, BLUE, 700)
    text(990, 337, "02  Spring Boot 應用程式  :8080", 33, TEAL, 700)
    text(2770, 337, "03  基礎設施與鏈網路", 33, PURPLE, 700)

    # Connectors are drawn before cards so they never obscure text.
    arrow([(850, 516), (915, 516), (915, 391), (1815, 391), (1815, 516), (1860, 516)], TEAL,
          label="WebSocket  ws://localhost:8080/ws/chat", label_at=(1100, 380))
    arrow([(470, 780), (470, 690)], BLUE, label="app.vue / ClientOnly", label_at=(220, 744))
    arrow([(470, 1040), (470, 1150)], BLUE, label="useApiGateway / $fetch", label_at=(220, 1102))
    arrow([(470, 1390), (470, 1520)], BLUE, label="預設 apiBase = /api/demo", label_at=(195, 1477))
    arrow([(1365, 690), (1365, 780)], TEAL, label="DTO / 參數驗證", label_at=(1165, 744))
    arrow([(1365, 1040), (1365, 1150)], TEAL, label="@Transactional", label_at=(1170, 1104))
    arrow([(1740, 910), (1780, 910), (1780, 1600), (1740, 1600)], TEAL)
    arrow([(1740, 1305), (1765, 1305), (1765, 1440), (3135, 1440), (3135, 1420)], TEAL,
          label="JPA / Hibernate → MySQL", label_at=(1920, 1432))
    arrow([(2250, 690), (2250, 780)], TEAL, label="歷史與對話焦點", label_at=(2045, 744))
    arrow([(2640, 566), (2760, 566)], PURPLE, both=True)
    arrow([(2640, 925), (2760, 925)], PURPLE, both=True)
    arrow([(2640, 640), (2675, 640), (2675, 1230), (2640, 1230)], TEAL)
    arrow([(2250, 1390), (2250, 1520)], TEAL, label="其他業務 / RAG", label_at=(2265, 1489))
    arrow([(2640, 1715), (2705, 1715), (2705, 665), (2760, 665)], PURPLE)
    arrow([(2640, 1290), (2705, 1290)], PURPLE)
    arrow([(2640, 1660), (2685, 1660), (2685, 1330), (2760, 1330)], PURPLE)
    arrow([(2640, 1000), (2665, 1000), (2665, 1175), (2760, 1175)], PURPLE)
    arrow([(1740, 1740), (1780, 1740), (1780, 1898), (2760, 1898)], TEAL,
          label="HTTP JSON-RPC / Beacon REST", label_at=(1940, 1890))

    # Frontend: the demo gateway and the Java REST endpoints are distinct.
    card(90, 440, 760, 250, "LlmChat.vue", [
        "登入後顯示聊天室；直接連 Java WebSocket",
        "串流回覆、API 詢問與「其他業務」RAG",
        "歷史列表／新對話／切換／搜尋／登出保存",
    ], BLUE, "即時通訊", 24)
    card(90, 780, 760, 260, "Nuxt 4.2.1 / Vue 3.5", [
        "app.vue → NuxtPage；開發服務 :3000",
        "/blockMain · /blockAccountMain · /blockAdmin",
        "Pinia wallet：錢包、帳戶與登出狀態",
        "Three.js / CSS：3D 場景與互動介面",
    ], BLUE, "畫面 / 狀態", 24)
    card(90, 1150, 760, 240, "前端 API Gateway", [
        "apiGateway plugin → useApiGateway",
        "ApiGateway → User / Block / TransferModule",
        "可由 runtimeConfig.public.apiBase 切換",
    ], BLUE)
    card(90, 1520, 760, 330, "Nuxt Nitro 示範 API", [
        "GET  /api/demo/users",
        "GET  /api/demo/blocks",
        "POST /api/demo/transfers",
        "demoValidation：驗證輸入與示範回應",
        "目前未由此端點代理至 Java REST API",
    ], BLUE, "示範", 24)
    card(90, 1960, 760, 245, "目前的前端整合範圍", [
        "錢包連線、餘額與部分管理操作使用示範資料",
        "聊天記憶與 RAG 由後端服務處理",
        "更換 apiBase 時仍須對齊後端路由與資料格式",
    ], ORANGE, size=24)

    # Backend API branch.
    card(990, 440, 750, 250, "REST Controllers", [
        "/eth/client/api · /eth/admin/api · /eth/core/api",
        "/api/eth/*：Admin / Client / Detail / Log CRUD",
        "Swagger / Postman / HTTP 用戶端可直接呼叫",
    ], TEAL, "HTTP", 24)
    card(990, 780, 750, 260, "API Services / 業務協調", [
        "ClientApiService / AdminApiService",
        "EthApiService：節點資訊與狀態",
        "使用者註冊、平台綁定、資料庫節點登錄",
        "部分餘額、Gas、轉帳、審核為示範回應",
    ], TEAL, size=24)
    card(990, 1150, 750, 240, "JPA 資料存取層", [
        "service/jpa → JpaRepository → Entity",
        "User / Node / CrossPlatform + ETH CRUD",
        "MySQL JDBC；正式設定 ddl-auto=none",
    ], TEAL)
    card(990, 1520, 750, 330, "鏈上讀取與節點介面", [
        "EthereumNodeRegistry → EthereumRpcClient",
        "EthereumNodeProperties：節點 URL / chain ID",
        "Execution / Beacon：餘額、同步、Peer 等",
        "AdminContractApi → Admin.sol test() → eth_call",
        "EthNodeInfoRegistry 載入 node_info JSON",
    ], TEAL, size=24)
    card(990, 1960, 750, 245, "共用設定與支援", [
        "CommonFunctions / AuthTokenService → Redis",
        "GlobalExceptionHandler：統一錯誤回應",
        "Swagger / Logback / StartupLogging",
    ], TEAL, size=24)

    # Backend AI branch.
    card(1860, 440, 780, 250, "ChatSocketHandler", [
        "ChatSocketConfig：/ws/chat、允許的 Origin",
        "一般聊天 → Ollama /api/chat 串流",
        "API / RAG → AgentHarness；Session 留在 JVM",
    ], TEAL, "WebSocket", 24)
    card(1860, 780, 780, 260, "ChatMemoryService", [
        "ChatMemoryStore → RedisChatMemoryStore",
        "近期訊息、人物／話題焦點 → Redis",
        "每 30 秒／登出／斷線檢查點 → MySQL",
        "重連時從 MySQL 恢復；依 owner 隔離對話",
    ], TEAL, size=24)
    card(1860, 1150, 780, 240, "Agent Harness", [
        "HTTP /api/agent/{operations,route,dispatch}",
        "AgentApiCatalog + AgentAccessPolicy + LLM",
        "API 分流只回傳計畫：executed=false",
    ], TEAL, size=24)
    card(1860, 1520, 780, 330, "RAG 檢索與回答", [
        "ConversationResolver / QueryRewriter：解析問句",
        "OllamaRagSearch：BGE-M3 → cosine Top-K",
        "只讀指定知識庫與 READY 文件的 JSON 向量",
        "AnswerComposer + PeopleDirectory / ExactContact",
        "引用來源核對；FocusTracker 更新對話焦點",
    ], TEAL, size=23)
    card(1860, 1960, 780, 245, "AI 執行設定", [
        "AgentModel → OllamaAgentModel → /api/chat",
        "分類、問句解析、生成共用可設定聊天模型",
        "逾時、佇列與輸出上限由後端管理",
    ], TEAL, size=24)

    # External infrastructure.
    card(2760, 440, 750, 250, "Ollama  :11434", [
        "/api/chat：聊天、意圖分類與 RAG 生成",
        "預設 Bonsai-27B Q1_0；可由 CHAT_MODEL 改寫",
        "/api/embed：bge-m3:latest，1024 維",
    ], PURPLE, "本機模型服務", 23)
    card(2760, 780, 750, 260, "Redis 7.4  :6379", [
        "短期聊天狀態、待保存訊息、對話焦點",
        "AuthTokenService：Token 保存與撤銷",
        "AOF everysec；noeviction；資料持久化",
        "Compose 管理；僅映射至本機 loopback",
    ], PURPLE, size=24)
    card(2760, 1150, 750, 270, "MySQL 8.4  :3306 / eth20", [
        "user_accounts / blockchain_nodes / platform_accounts",
        "eth_admin / eth_client / eth_client_detail / eth_log",
        "chat_memory_conversation / chat_memory_message",
        "rag_*：knowledge_base / document / chunk / embedding",
    ], PURPLE, "JPA + JDBC", 22)

    rect(2760, 1520, 750, 685, "#ffffff", "#d8e2ed")
    text(2788, 1572, "私有 Ethereum PoS 網路", 30, PURPLE, 700)
    text(2788, 1616, "Chain ID 32382 · Docker network eth-private", 24, MUTED)
    rect(2786, 1650, 333, 318, "#f5f0fc", "#ded1ee", 14)
    rect(3151, 1650, 333, 318, "#f5f0fc", "#ded1ee", 14)
    text(2805, 1693, "node-1", 29, PURPLE, 700)
    text(3170, 1693, "node-2", 29, PURPLE, 700)
    lines(2805, 1735, ["Geth 1.17.2", "HTTP RPC :8545", "↕ Engine API :8551", "Prysm 7.1.3", "Beacon REST :3500", "Validator：設定為啟用"], 22, 37)
    lines(3170, 1735, ["Geth 1.17.2", "HTTP RPC :8546", "↕ Engine API :8551", "Prysm 7.1.3", "Beacon REST :3501", "Validator：設定為停用"], 22, 37)
    arrow([(2952, 1968), (2952, 1987), (3318, 1987), (3318, 1968)], PURPLE, both=True)
    text(3135, 1980, "P2P", 19, PURPLE, 600, "middle")
    lines(2788, 2015, [
        "Execution：devp2p :30303；Consensus：libp2p :13000",
        "Engine API：容器內 :8551 / JWT；兩節點同步鏈資料",
        "Admin.sol 已有唯讀 test()；Client.sol 目前為空合約",
        "Validator 標示依應用設定；不代表即時執行狀態",
    ], 23, 42)

    # Operational context stays separate from runtime application dependencies.
    text(95, 2378, "04  開發、資料匯入與執行邊界", 33, INK, 700)
    card(90, 2420, 1080, 228, "本機啟動與觀測", [
        "start-servers.bat → PowerShell runner → Compose MySQL / Redis",
        "Spring Boot local :8080 + Nuxt dev :3000；Swagger /v3/api-docs",
        "Logback → Console + logs/eth2.0-app.log；H2 僅供測試",
    ], BLUE, size=24)
    card(1210, 2420, 1080, 228, "離線 RAG 文件匯入", [
        "scripts/rag.mjs：Markdown → 分段 → Ollama /api/embed → MySQL",
        "保存來源、版本、模型 digest；聊天每次提問重新檢索並附引用",
        "rag_* 採 MySQL JSON 向量；目前由 Java 計算 cosine similarity",
    ], TEAL, size=24)
    card(2330, 2420, 1180, 228, "可選服務與獨立模組", [
        "Kafka :9092 / test-topic：測試用收發；local profile 停用 listener",
        "Kafka 需另行提供 broker；未納入聊天記憶或 RAG 管線",
        "ai_springagent/：獨立 Gradle 專案，目前僅應用骨架",
    ], ORANGE, "未接入主要 AI 管線", 24)

    parts.append('<path d="M 95 2694 H 3505" stroke="#d1deeb" stroke-width="2"/>')
    text(95, 2740, "箭頭表示主要呼叫／資料依賴，雙向表示讀寫或回應；內部實作細節以各卡片列示。", 23, MUTED)
    text(95, 2780, "依兩個工作目錄的現有程式碼、application*.properties、compose.yaml 與 node_info/eth-nodes.json 繪製；未進行服務健康檢查。", 22, MUTED)
    parts.append('</g></svg>')
    return "\n".join(parts)


def main():
    svg = build_svg()
    ET.fromstring(svg)
    assert all(0 <= x <= WIDTH and 0 <= y <= HEIGHT for x, y, _ in text_boxes)
    svg_path = ROOT / "system-architecture.svg"
    png_path = ROOT / "system-architecture.png"
    svg_path.write_text(svg, encoding="utf-8")

    browser = next((str(p) for p in [
        Path(os.environ.get("PROGRAMFILES", "C:/Program Files")) / "Google/Chrome/Application/chrome.exe",
        Path(os.environ.get("PROGRAMFILES(X86)", "C:/Program Files (x86)")) / "Microsoft/Edge/Application/msedge.exe",
    ] if p.is_file()), None) or shutil.which("chromium") or shutil.which("google-chrome")
    if not browser:
        raise RuntimeError(f"SVG saved to {svg_path}; install Chrome or Edge to render PNG.")

    with tempfile.TemporaryDirectory(prefix="architecture-render-") as temp:
        page = Path(temp) / "architecture.html"
        page.write_text('<!doctype html><meta charset="utf-8"><style>html,body{margin:0;overflow:hidden;background:#f5f8fc}svg{display:block}</style>' + svg, encoding="utf-8")
        result = subprocess.run([
            browser, "--headless=new", "--disable-gpu", "--no-sandbox", "--in-process-gpu", "--no-first-run",
            "--no-default-browser-check", "--disable-background-networking",
            "--disable-extensions", "--hide-scrollbars", "--force-device-scale-factor=1",
            "--disable-dev-shm-usage", "--disable-crash-reporter",
            f"--user-data-dir={Path(temp) / 'profile'}",
            f"--window-size={WIDTH},{HEIGHT}", "--virtual-time-budget=3000",
            f"--screenshot={png_path}", page.as_uri(),
        ], capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=60)
        if result.returncode != 0 or not png_path.is_file():
            raise RuntimeError(f"Browser PNG export failed: {result.stderr[-2000:]}")

    with png_path.open("rb") as image:
        header = image.read(24)
    assert header[:8] == b"\x89PNG\r\n\x1a\n", "Invalid PNG signature"
    actual_size = struct.unpack(">II", header[16:24])
    assert actual_size == (WIDTH, HEIGHT), f"Unexpected PNG dimensions: {actual_size}"
    print(json.dumps({
        "png": str(png_path), "svg": str(svg_path),
        "dimensions": list(actual_size), "png_bytes": png_path.stat().st_size,
    }, ensure_ascii=False))


if __name__ == "__main__":
    main()
