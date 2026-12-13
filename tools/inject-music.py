#!/usr/bin/env python3
"""给飞牛音乐网页注入播放上报脚本，支持备份与恢复。"""
import argparse
import os
import re
import shutil
import sys

DEFAULT_INDEX = "/usr/local/apps/@appcenter/trim.music/static/index.html"
MARKER = "aurora-player"


def build_tag(port):
    return (
        "<script>/*aurora-player*/(function(){"
        "var s=document.createElement(\"script\");"
        "s.src=\"http://\"+location.hostname+\":%d/player.js?v=6\";"
        "s.async=true;document.body.appendChild(s);})();</script>" % port
    )


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--music-index", default=DEFAULT_INDEX)
    ap.add_argument("--backup", default="")
    ap.add_argument("--bridge-port", type=int, default=8791)
    ap.add_argument("--restore", action="store_true")
    args = ap.parse_args()

    index = args.music_index
    backup = args.backup or (index + ".aurora.bak")
    if not os.path.isfile(index):
        print("skip: 找不到飞牛音乐首页 %s" % index)
        return 0

    if args.restore:
        if os.path.isfile(backup):
            shutil.copy2(backup, index)
            print("restored: %s" % index)
        else:
            print("skip: 没有备份 %s" % backup)
        return 0

    text = open(index, encoding="utf-8").read()
    if not os.path.isfile(backup):
        shutil.copy2(index, backup)
        print("backup: %s" % backup)

    text = re.sub(r"<script>/\*(?:jiguang|aurora)-player\*/.*?</script>", "", text, flags=re.S)
    tag = build_tag(args.bridge_port)
    if "</body>" in text:
        text = text.replace("</body>", tag + "</body>")
    else:
        text += tag
    open(index, "w", encoding="utf-8").write(text)
    print("injected: %s (port %d)" % (index, args.bridge_port))
    return 0


if __name__ == "__main__":
    sys.exit(main())
