# RagdollBox 2 Unpacking

把 RagdollBox 2 的 APK 解成本地可用的 `res://` 资源树。

RagdollBox 2 用 Godot 4.7 的 `custom_build`，资源打包在 `assets/assets.sparsepck` 里：目录与每个文件块都用 AES-256-CFB 加密，块文件名与内容、路径都没有关系。这个应用做三件事：

1. 读出 APK 里的 sparse PCK 头，解出加密目录，用 MD5 自证；
2. 用内置密钥解密全部文件块，按原路径铺开；
3. 密钥对不上时，在 `libgodot_android.so` 的只读段里把密钥找出来再解。

解包产物写到 `Android/data/com.cowcowb.rdb2unpack/files/out/<版本>/`，完成后可以导出成 zip 或转移到自选目录。

## 状态

开发中。界面基于 [KernelSU Style UI Kit](https://github.com/chenaizhang/KernelSU-Style-UI-Kit)，Material 3 与 Miuix 两套界面并存。

## 构建

全部构建在 GitHub Actions 上完成，仓库不需要本地 Android SDK：

- 推送 `main` 自动构建，产物在 Actions 的 `ragdollbox2-unpacking-apk` artifact；
- 在 Actions 页面手动触发（workflow_dispatch）会额外发布一个 Release。

本地构建：

```bash
./gradlew :app:assembleDebug
```

需要 JDK 21、Android SDK Platform 37 与 Build Tools 37.0.0。

## 许可

见 [LICENSE](LICENSE)（Apache-2.0，继承自 UI 基座）。
