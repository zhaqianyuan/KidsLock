## 变更影响

- [ ] 只修改 server/docs/tests/scripts，不构建 APK
- [ ] 修改 app/Gradle/Manifest/布局/Java，需要构建 APK
- [ ] 修改 shared，已确认是否影响 APK
- [ ] 本次没有修改 main

## 文案

- [ ] 没有新增硬编码的后端错误/日志/状态文案
- [ ] 新文案已放入 `admin-messages.json` 或 `devices-messages.json`
- [ ] 顶层分类为 errors/logs/status，消息 key 大写
- [ ] 历史硬编码没有被本次改动扩大

## 兼容性

- [ ] 旧 App 的 `/api/next`、`/api/submit` 等接口保持兼容
- [ ] 新接口失败不会影响取题、锁屏、答题
- [ ] 没有引入强制统一校验

## 验证

- [ ] 后端 API 合同测试通过
- [ ] 需要时已构建 APK
- [ ] 安装/真机测试情况已说明
- [ ] 临时脚本和临时文件已清理
