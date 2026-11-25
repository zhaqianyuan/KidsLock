# scripts

## gen_icons.py

生成电视端兼容的 PNG 图标和 banner。

```bash
pip install pillow
python scripts/gen_icons.py
```

生成：

- `app/src/main/res/mipmap-*/ic_launcher.png`
- `app/src/main/res/mipmap-*/ic_launcher_round.png`
- `app/src/main/res/drawable-xhdpi/tv_banner.png`

说明：

- 脚本路径相对仓库根目录，不依赖当前工作目录；
- 字体按 Windows / Linux / macOS 顺序 fallback，找不到时使用 Pillow 默认字体；
- 生成的 PNG 已提交仓库，脚本不会自动参与构建，只在需要更换图标/banner 时手动运行。
