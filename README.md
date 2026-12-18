# 广东麻将 · 红中癞子

单人对电脑的广东麻将（红中癞子玩法）Android 游戏。

- 目标平台：Android 17 (API 37)，兼容 HarmonyOS 4.2（minSdk 24，无 GMS 依赖）
- 构建：GitHub Actions 云编译（AGP 9.4 + Gradle 9.6）
- 玩法：136 张牌、红中作癞子百搭、碰杠不吃、番型含清一色/混一色/碰碰胡/七对/平胡等
- 难度：简单 / 普通 / 困难 三档 AI

## 牌面素材

全套牌面+牌背来自 [xiyoufang/mahjong](https://github.com/xiyoufang/mahjong)（开源 Cocos2d-x 中国麻将游戏，国内常见样式：红字萬、凤凰一条、编织六索、绿牌背），取其 `Resources/res/GameLayer/Mahjong/2` 竖牌图。

## 应用图标

`res/mipmap-*/` 图标基于网上收集的麻将牌素材制作。
