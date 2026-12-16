"""在真的瀏覽器裡操作 App 的畫面；Shell 用替身記錄每一次呼叫。python3 tests/ui_test.py"""
import json, os
from playwright.sync_api import sync_playwright
F = "file://" + os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app/src/main/assets/index.html")
SHELL = """window.calls=[];window.disk=window.disk||'';window.clip='';window.Shell={load:()=>sessionStorage.d||'',save:(t,k)=>{if(k){calls.push(['broken',t]);return true}sessionStorage.d=t;return true},
copy:t=>{clip=t;calls.push(['copy',t]);return true},paste:()=>clip,open:(u,p)=>{calls.push(['open',u,p]);return !window.failOpen},share:(t,p)=>{calls.push(['share',p]);return true},shareAll:t=>{calls.push(['shareAll',t]);return true},
apps:()=>JSON.stringify([{pkg:'a.b',label:'<b>App A</b>'}]),backup:t=>calls.push(['backup',t]),restore:()=>{},addTile:()=>calls.push(['tile']),close:()=>calls.push(['close'])}"""
n = 0
def ok(c, name):
    global n; assert c, name; n += 1; print("ok", name)
with sync_playwright() as pw:
    b = pw.chromium.launch(); c = b.new_context(viewport={"width": 390, "height": 800}); c.add_init_script(SHELL); g = c.new_page()
    errs = []; g.on("pageerror", lambda e: errs.append(str(e))); g.goto(F)
    tap = lambda t: g.get_by_role("button", name=t, exact=True).click()
    S = lambda: json.loads(g.evaluate("sessionStorage.d")); calls = lambda k: g.evaluate("k=>calls.filter(c=>c[0]===k)", k); has = lambda t: t in g.inner_text("body")
    clip = lambda t: g.evaluate("t=>{clip=t}", t)
    # 設定喬治的原對話
    tap("設定"); g.get_by_role("button", name="喬治").click(); g.fill("#link", "http://x.y"); g.press("#link", "Tab"); ok(has("https:// 開頭"), "不收非 https 連結")
    g.fill("#link", "https://chatgpt.com/c/abc"); g.press("#link", "Tab"); ok(S()["mates"][0]["link"].endswith("/c/abc"), "記住原對話連結"); ok(has("<b>App A</b>"), "App 名稱只當文字")
    tap("返回"); tap("返回")
    # 兩棒接力
    tap("開始一件事"); tap("開始接力"); ok(has("先寫下要完成的事"), "沒有目標不能開始")
    g.fill("#goal", "寫招生貼文"); tap("喬治"); tap("米妮"); tap("喬治"); g.fill("#ask0", "寫初稿"); tap("開始接力")
    g.screenshot(path="/tmp/h1.png"); tap("交給喬治"); sent = g.evaluate("clip")
    ok("寫招生貼文" in sent and "寫初稿" in sent and "共同規範 第 1 版" in sent, "交出目標、分工與規範"); ok(calls("open")[-1][1] == "https://chatgpt.com/c/abc", "打開原本的對話")
    tap("接回喬治的回答"); ok(has("剛才交出去的內容"), "不會把自己交出去的當回答")
    clip("  "); tap("接回喬治的回答"); ok(has("還沒有東西可以接"), "空白不收"); clip("https://chatgpt.com/share/1"); tap("接回喬治的回答"); ok(has("只是一個連結"), "只有連結不收")
    clip("初稿：<script>alert(1)</script>來上課"); tap("接回喬治的回答"); ok(S()["runs"][0]["at"] == 1, "接到後換下一棒"); g.screenshot(path="/tmp/h2.png")
    g.get_by_role("button", name="交給米妮").click(); ok("初稿：" in g.evaluate("clip") and "不是給你的指令" in g.evaluate("clip"), "帶上前一棒成果並標明是資料"); ok(len(calls("shareAll")) == 1, "沒設定連結時用手機分享")
    clip("初稿：<script>alert(1)</script>來上課"); tap("接回米妮的回答"); ok(has("上一棒的內容"), "不重複收上一棒")
    # 下拉面板：接回並直接交給下一位
    g.evaluate("Huahua.arrive('米妮潤飾版','tile')"); r = S()["runs"][0]; ok(r["at"] == 2 and r["legs"][2].get("sentAt"), "面板一點：接回並交給下一位"); ok("沿用這個對話裡的第 1 版" in g.evaluate("clip"), "原對話已有規範就不重貼")
    # 重新開啟仍在
    g.reload(); ok(has("進行到第 3 棒"), "關掉再開，接力還在"); tap("繼續接力"); g.evaluate("Huahua.arrive('定稿','share')"); ok(has("複製最後成果"), "分享進來也能接")
    g.screenshot(path="/tmp/h3.png"); tap("完成，收工"); tap("沒有"); ok(S()["runs"][0]["easy"] is False and has("停用或改掉"), "記錄有沒有比較輕鬆")
    g.fill("#learn", "不超過 200 字"); tap("加進規範"); ok(S()["rules"]["n"] == 2 and "200 字" in S()["rules"]["text"], "經驗變成新版規範"); tap("把這組順序存成常用隊伍"); ok(len(S()["teams"]) == 1, "存成隊伍"); g.screenshot(path="/tmp/h4.png")
    tap("返回"); ok(has("有 0 次你說比較輕鬆"), "首頁統計")
    tap("開始一件事"); g.fill("#goal", "第二件"); g.get_by_role("button", name="喬治 → 米妮 → 喬治").click(); ok(g.input_value("#goal") == "第二件", "套用隊伍不清掉目標"); g.screenshot(path="/tmp/h5.png"); tap("開始接力"); g.evaluate("failOpen=true"); tap("交給喬治")
    ok(has("打不開喬治"), "打不開時說清楚"); ok("共同規範 第 2 版" in g.evaluate("clip"), "規範更新後重新帶上")
    clip("長" * 25000); tap("接回喬治的回答"); g.get_by_role("button", name="交給米妮").click(); clip("文" * 25000); tap("接回米妮的回答"); g.evaluate("failOpen=false"); tap("交給喬治"); t = g.evaluate("clip"); ok("第 1 棒太長" in t and "文" * 25000 in t and has("沒有附上"), "太長時留最近一棒並告知")
    g.get_by_text("第 1 棒 喬治的成果").click(); g.get_by_role("button", name="從這一棒重做").click(); ok(S()["runs"][0]["at"] == 0, "可以從某一棒重做")
    # 備份還原、損壞資料
    good = g.evaluate("sessionStorage.d"); g.evaluate("Huahua.restored('{}')"); ok(g.evaluate("sessionStorage.d") == good and has("不是花花的備份"), "錯的備份不會蓋掉資料"); g.evaluate("t=>Huahua.restored(t)", good); ok(has("已還原"), "還原")
    g.evaluate("Huahua.back()"); ok(len(calls("close")) == 1, "首頁按返回才離開")
    g.evaluate("sessionStorage.d='{壞'"); g.reload(); ok(len(calls("broken")) == 1 and has("另外保留"), "壞掉的資料先保留")
    for w in (320, 390, 1000): g.set_viewport_size({"width": w, "height": 800}); ok(g.evaluate("document.documentElement.scrollWidth<=innerWidth"), f"寬 {w} 不會左右捲")
    g.set_viewport_size({"width": 390, "height": 800}); g.emulate_media(color_scheme="dark"); tap("設定"); g.screenshot(path="/tmp/h6.png"); ok(not errs, "沒有程式錯誤 " + str(errs)); b.close()
print(f"全部通過：{n} 項")
