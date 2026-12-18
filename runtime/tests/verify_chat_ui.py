"""Exercise the actual offline APK page with a mock Android bridge. Requires Playwright and Chromium."""
import shutil
import sys
import zipfile

from playwright.sync_api import sync_playwright


def verify(page, html):
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.on("request", lambda request: errors.append("Unexpected network request " + request.url))
    page.evaluate("window.actions=[]; window.Native={post:s=>actions.push(JSON.parse(s))}")
    page.set_content(html)

    def emit(event, **params):
        page.evaluate("([e,p])=>receive(e,p)", [event, params])

    def last():
        return page.evaluate("actions[actions.length-1]")

    assert last() == {"action": "ready"}
    emit("state", busy=False, logged=False, online=False, action="启动容器")
    assert page.locator("#approval").is_disabled()
    page.click("#login")
    assert last()["action"] == "account"
    online = dict(logged=True, online=True, action="退出账号")
    emit("state", busy=False, **online)
    page.set_viewport_size(dict(width=320, height=568))
    assert page.locator("#approvalLabel").inner_text() == "请求批准"
    page.click("#approval")
    assert page.locator(".modeOption").count() == 3
    assert page.locator(".modeOption[aria-pressed=true]").get_attribute("data-mode") == "ask"
    page.click(".modeHelp")
    assert page.locator(".approvalSheet .info").is_visible()
    page.click(".modeOption[data-mode=assist]")
    assert last() == dict(action="approvalMode", mode="assist")
    emit("approvalMode", mode="assist")
    page.click("#approval")
    page.click(".modeOption[data-mode=full]")
    assert last() == dict(action="approvalMode", mode="full")
    # A cancelled native dialog emits no event. Never elevate on the web click alone.
    assert page.locator("#approvalLabel").inner_text() == "帮我批准"
    emit("approvalMode", mode="full")
    assert page.locator("#approvalLabel").inner_text() == "完全访问权限"
    emit("state", busy=True, running=True, **online)
    assert page.locator("#approval").is_disabled()
    emit("state", busy=False, **online)
    page.click("#approval")
    page.click(".modeOption[data-mode=ask]")
    assert last() == dict(action="approvalMode", mode="ask")
    emit("approvalMode", mode="ask")
    assert page.locator("#approvalLabel").inner_text() == "请求批准"
    for width, height in [(320, 568), (360, 380), (650, 360), (800, 1024), (390, 824)]:
        page.set_viewport_size(dict(width=width, height=height))
        assert page.evaluate("document.documentElement.scrollWidth===window.innerWidth")
        assert page.locator("#input").is_visible()
    page.click("#ideas button:nth-child(2)")
    page.click("#send")
    assert "pwd" in last()["text"] and last()["action"] == "send"
    emit("title", id="1", title="检查目录")
    emit("user", text=last()["text"])
    emit("state", busy=True, running=True, status="正在回复", **online)
    emit("delta", text="已读取")
    emit("delta", text=" **工作区**")
    emit("complete")
    assert page.locator("article strong").inner_text() == "工作区"
    emit("command", running=True, command="pwd", status="执行中", output="")
    emit("command", command="pwd", status="退出 0", output="/root/project")
    page.click("summary")
    assert page.locator("details[open]").count() == 1
    page.click("details .snippet:last-child .copy")
    assert last() == dict(action="copy", text="/root/project")
    page.click("#send")
    assert last()["action"] == "stop"
    emit("state", busy=False, **online)
    emit("complete", text='''<img src=x onerror="alert(1)">
[link](javascript:alert(1)) ![image](https://example.org)
```js
const x = "</code><script>bad()</script>"
```''')
    assert page.locator("article img,article script,article a").count() == 0
    assert page.locator("article code .token").count() > 0
    page.fill("#input", "保留草稿")
    page.click("#menu")
    assert last()["action"] == "list"
    initial = last()["request"]
    page.fill("#query", "目录")
    for _ in range(30):
        if last().get("query") == "目录":
            break
        page.wait_for_timeout(50)
    assert last().get("query") == "目录"
    emit("threads", request=initial, rows=[dict(id="1", title="过期", time=1)])
    assert not page.locator(".thread").count()
    emit("threads", request=last()["request"], rows=[dict(id="2", title="目录", time=2)])
    page.click(".thread button:first-child")
    assert last() == dict(action="open", id="2")
    emit("clear", id="2", title="目录")
    emit("history", rows=[dict(role="assistant", text="最新")], next="page2")
    page.click("#earlier")
    assert last() == dict(action="older", id="2", cursor="page2")
    emit("history", rows=[dict(role="user", text="最早")], older=True, next="")
    assert page.locator("#messages > :first-child").inner_text() == "最早"
    emit("clear", id="1", title="检查目录")
    assert page.input_value("#input") == "保留草稿"
    emit("clear", forget=True)
    assert not page.input_value("#input")
    assert not page.locator(".thread").count()
    projects = [dict(id="default", label="默认项目", cwd="/root/project"),
                dict(id="p01ab23456789", label="示例项目", cwd="/root/projects/p01ab23456789")]

    def project(i):
        emit("projects", **projects[i], rows=projects, installed=True)

    project(0)
    page.fill("#input", "项目 A 草稿")
    page.click("#menu")
    page.click("#switcher")
    page.click("#tools button")
    assert last()["op"] == "createProject"
    page.click(".entry:nth-child(2) .icon")
    assert last()["op"] == "renameProject"
    page.click(".entry:nth-child(2) .entryMain")
    assert last()["op"] == "select" and last()["id"] == projects[1]["id"]
    emit("clear", project=projects[1]["id"])
    project(1)
    assert page.input_value("#input") == ""
    assert page.locator("#projectLabel").inner_text() == "示例项目"
    page.click("#location")
    assert last()["op"] == "list" and last()["project"] == projects[1]["id"]
    emit("files", path="", count=1, offset=0, rows=[dict(name="src", kind="dir", size=0)])
    page.click(".entryMain")
    assert last()["path"] == "src"
    files = dict(path="src", count=1, offset=0, rows=[dict(name="main.py", kind="file", size=8)])
    emit("files", **files)
    page.click(".entry:last-child .entryMain")
    assert last()["op"] == "read"
    emit("files", path="src", file="main.py", text="print(1)", revision="v1")
    page.fill("#editor", "print(2)")
    page.click("#deskBack")
    assert page.locator("#discard").is_visible()
    page.click("#keep")
    page.click("#save")
    assert last()["op"] == "save" and last()["text"] == "print(2)" and last()["revision"] == "v1"
    emit("fileBusy", value=True)
    assert page.locator("#editor").evaluate("e=>e.readOnly")
    emit("fileBusy", value=False)
    emit("files", **files)
    for i, op in enumerate(["file", "dir", "import", "export"]):
        page.locator("#tools button").nth(i).click()
        assert last()["op"] == op and last()["path"] == "src"
    page.click(".deleteEntry")
    assert last()["op"] == "remove" and last()["name"] == "main.py"
    page.click("#deskClose")
    emit("clear", project="default")
    project(0)
    assert page.input_value("#input") == "项目 A 草稿"
    page.click("#more")
    assert last()["op"] == "storage"
    emit("storage", project=1024, ubuntu=1048576, free=2097152)
    assert "1.0 KiB" in page.locator("#capacity").inner_text()
    print("PASS: project switching, drafts, file browser, editor, transfer actions and storage")
    page.click("#dismiss")
    page.click("#counter")
    assert page.locator("#insights").is_visible()
    page.click("#refreshLimits")
    assert last() == {"action": "limits"}
    emit("limits", failed=True, windows=[])
    assert "未取得" in page.inner_text("#statsBody")

    def quota(used, reset=2000000000):
        emit("limits", failed=False, time=1797573000000, windows=[
             dict(bucket="codex", kind="primary", used=used, minutes=300, reset=reset)])

    page.click("#refreshLimits")
    quota(12)
    assert "88% 剩余" in page.inner_text("#statsBody")
    page.click("#adjustModel")
    assert last() == {"action": "models"}
    emit("catalog", rows=[dict(name="test-model", levels=["low", "medium"], level="low")])
    page.select_option("#selectEffort", "medium")
    page.click("#applyModel")
    assert last() == dict(action="chooseModel", model="test-model", effort="medium")
    emit("modelInfo", model="test-model", effort="medium", pending=True)
    page.click("#compareTab")
    page.click("#startSample")
    quota(12)
    page.click("#statsClose")
    emit("meter", kind="start", model="test-model", effort="medium")
    t = dict(input=100, cached=40, output=20, reasoning=12, total=120)
    for mult in [1, 1, 2]:
        emit("meter", kind="usage", last=t, total={k: mult*v for k, v in t.items()})
    emit("meter", kind="terminal", status="started")
    emit("meter", kind="terminal", status="exit", exit=0)
    emit("meter", kind="finish", status="completed", ms=2150)
    page.click("#counter")
    page.click("#endSample")
    quota(15)
    page.locator(".checkpoint input").first.fill("84")
    page.locator(".checkpoint input").last.fill("82")
    assert "手机减电脑 1 个百分点" in page.inner_text("#statsBody")
    page.click("#copySummary")
    summary = last()["text"]
    assert "输入 200 其中缓存 80" in summary and "用量更新 2 次" in summary
    assert "成功 1" in summary and "test-model" in summary
    assert "print(2)" not in summary and "main.py" not in summary
    page.click("#endSample")
    quota(3, reset=2100000000)
    assert "无法比较" in page.inner_text("#statsBody")
    assert not page.locator(".checkpoint input").count()
    page.click("#overviewTab")
    assert "240 tokens" in page.inner_text(".turnStats")
    emit("clear", forget=True)
    assert page.locator("#insights").is_hidden() and not page.inner_text("#statsBody")
    print("PASS: quota errors and resets, model choice, deduplicated totals, terminal metrics, comparison and logout")
    assert not errors, errors
    print("PASS: offline chat, layouts, streaming, copy, stop, markup safety, search, paging and drafts")


if __name__ == "__main__":
    with zipfile.ZipFile(sys.argv[1]) as apk, sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=shutil.which("chromium"))
        verify(browser.new_page(is_mobile=True, has_touch=True), apk.read("assets/chat.html").decode())
        browser.close()
