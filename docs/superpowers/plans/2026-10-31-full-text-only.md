# 全文直传 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 完整正文单请求讲解与建记忆，移除30%和子agent。
**Architecture:** FullBookContext仅构造完整sources；AiEngine直接调用Provider，超预算明确失败。原结构化JSON、引用及记忆确认保留。
**Tech Stack:** Kotlin / Android Views / BigInteger / HTTPS。
**Spec:** docs/superpowers/specs/2026-10-31-full-text-only-design.md。

## Global Constraints
- 保留当前未提交的真实测试修复、用户书籍/密钥/历史；不写密钥到仓库或APK。
- 不使用节选、分配子任务、截断正文作为超预算后备。

## Review Focus
- 全文超过此前30%但未超预算时仍一次发送全部字符，含书尾。
- 超预算不发请求、不保存讲解、不读取旧子任务缓存。
- 全文建记忆仅一次请求且旧记忆仍需确认。
- 重试沿用问题与历史，重新发全文。
- DeepSeek预设1M可修改，无固定上下文上限。

### Task 1: 全文请求与记忆
- [ ] 写全文/不截断/不触发子调用、预算失败、单请求建记忆与重试回归并观察RED。
- [ ] 实现FullBookContext，替换AiEngine讲解/分析；删除WholeBookReader和分工测试。
- [ ] 完整JVM与设备测试通过。

### Task 2: 配置、实书与交付
- [ ] 原生Flash/Pro预设1M、说明移除30%，更新0.4.0。
- [ ] 独立审阅，构建/lint/签名；实书全文真实AI调用、引用跳转。
- [ ] 完成使用说明、验证记录和APK交付。
