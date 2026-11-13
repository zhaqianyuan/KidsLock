# 题库后台服务（NAS）

儿童锁屏 App 的在线题库后端：单文件 Python 服务，仅用标准库（Excel 导入导出额外需要 openpyxl）。

## 接口

| 接口 | 方法 | 说明 |
|---|---|---|
| `/api/next` | GET | 出题：参数 `child_id`、`count`、`grade`、`edition`，返回 `{"questions":[...]}` |
| `/api/submit` | POST | 回传答题结果（form：`child_id`、`results` JSON 数组） |
| `/admin` | GET | 浏览器编辑后台：增删改查、科目管理、掌握度查看、Excel / JSON 导入导出 |

## 运行

需要 Python 3.8+。

```bash
python3 server.py          # 默认 8000 端口
python3 server.py 8080     # 指定端口
```

启动后：

- 电视端「在线题库」填 `http://<NAS_IP>:8000`，孩子ID 填任意字符串（后台会自动创建）
- 浏览器打开 `http://<NAS_IP>:8000/admin` 编辑题库

Excel 导入导出需要 `pip install openpyxl`；不装也能正常出题、答题、保存 JSON。

## 数据文件

- `questions.json`：优先读 `server/questions.json`；不存在时回退到 `../app/src/main/assets/questions.json`。
  在仓库里直接运行即可使用 App 内置题库；部署到 NAS 时建议把题库文件放到 `server/` 下（或把仓库目录结构一起拷过去）。
- `mastery.json`：运行时自动生成，保存每个孩子的知识点掌握度，已加入 `.gitignore`。

## 注意

- `/admin`、`/api/save` 没有登录鉴权，只在内网使用，不要映射到公网。
- 默认监听 `0.0.0.0:8000`，NAS 防火墙需放行该端口。
