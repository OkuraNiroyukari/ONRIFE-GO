# ONRIFE-GO

安卓端的**图片 / 视频超分**与**视频补帧**工具，全部推理在本地完成，不联网、不上传任何文件。

- 超分引擎：waifu2x cunet（ncnn + Vulkan / CPU）
- 补帧引擎：RIFE v4.6 / v4 / anime（ncnn）
- 纯原生推理 + MediaCodec 编解码，无 FFmpeg 依赖
- 版本：1.0（versionCode 73） · 平台：Android 8.0+ / arm64-v8a

> 安装包在右侧 [Releases](../../releases) 下载，模型已内置，装完即用。

---

## 功能

### 一、图片超分

| 能力 | 说明 |
| --- | --- |
| 放大倍率 | 2× / 4× / 8×（8× 为多轮 2× 叠加） |
| 降噪档位 | T0 不降噪、T1 轻度、T2 中等、T3 强 |
| 输出格式 | PNG / JPG / WebP |
| 渲染后端 | Vulkan（GPU 加速）、CPU 安全模式（单线程）、CPU 全核 |
| 尺寸保护 | 输入按倍率自动限制，保证输出长边不超过 4096，避免 OOM |
| 结果预览 | 处理完成后直接在页面预览，可保存到相册 |

### 二、视频超分

| 能力 | 说明 |
| --- | --- |
| 流程 | MediaCodec 解码 → 逐帧超分 → 硬件编码 → MediaMuxer 封装 |
| 倍率 | 2× / 4×（输出长边超过 3840 时等比缩到 3840） |
| 降噪 | T0–T3，与图片共用同一套模型 |
| 音频 | AAC 原样直通，不重编码 |
| 进度 | `第 x/y 帧 · 百分比`，可随时取消（取消会删除半成品） |
| 输出 | `Movies/ONRIFE/ONRIFE_*.mp4` |

### 三、视频补帧（RIFE）

| 能力 | 说明 |
| --- | --- |
| 帧率倍数 | 2× / 4× / 8×，输出上限 240fps |
| 模型 | v4.6（默认）、v4（轻量）、anime（动画向）；HD / UHD 支持自行导入 |
| 质量档 | 高质量（整帧 + fp16）、均衡、省电（分块 + 关闭 fp16） |
| 时间步 | 一次生成 N−1 张中间帧（`t = k/N`），不落中间文件 |
| 长视频 | 每 300 源帧切段编码，段间复用上一帧，接缝连续 |
| 断点续跑 | 中断后再打开同一视频，提示"上次处理到第 N 帧"，可继续 |
| 场景切换 | 32×18 灰度签名比对，硬切处跳过插值，避免糊成一团 |
| VFR | 输出时间戳沿用源 PTS，可变帧率不漂移 |
| 队列 | 可把多个视频加入队列依次处理，单个失败自动继续 |
| 240fps 保护 | 连续两次确认（猫娘语气），避免误开长任务 |

### 四、界面与设置

- 浅色主题 + 插画背景（70% 不透明度），横竖屏自适应
- 首页「最近任务」读取真实生成的文件：缩略图、点击打开、长按删除（仅首页移除 / 从相册删除）
- 设置页：设备信息、Vulkan / OpenGL 检测、硬件编码能力、原生库自检、日志查看与导出、模型缓存重建
- 自检项：环境检测、CPU 测试、CPU 全核、Vulkan 测试、Net 冒烟、补帧自检（GPU / CPU）

---

## 界面截图

| 首页 | 设置 | 关于 |
| --- | --- | --- |
| ![home](docs/readme/home.jpg) | ![settings](docs/readme/settings.jpg) | ![about](docs/readme/about.jpg) |

---

## 技术栈

| 模块 | 实现 |
| --- | --- |
| 语言 | Java 8 + C++（JNI） |
| 推理 | [ncnn](https://github.com/Tencent/ncnn)（Vulkan + CPU），静态链接 |
| 超分模型 | waifu2x cunet（4 档降噪，每档 2×） |
| 补帧模型 | [RIFE](https://github.com/nihui/rife-ncnn-vulkan) v4.6 / v4 / anime |
| 编解码 | MediaCodec（YUV420Flexible）+ MediaMuxer，音频直通 |
| 构建 | aapt2 → javac → d8 → zipalign → apksigner（`build-apk.ps1`） |
| 依赖 | 不使用 AndroidX / Gradle / FFmpeg |

---

## 构建

源码不含模型与预编译 `.so`（体积与版权原因），补齐方式见 [`MODELS.txt`](MODELS.txt)。

需要：

- JDK 17
- Android SDK：build-tools 35.0.0、platforms/android-35
- Android NDK 29
- ncnn 预编译包（android-vulkan，arm64-v8a）

补齐资源后，在 Windows 上执行：

```powershell
.\build-apk.ps1
```

产物：`out/ONRIFE-GO-1.0.apk`

原生库需要自行编译：

```text
app/jni/sr.cpp       图片 / 视频超分（waifu2x）
app/jni/rife_jni.cpp 补帧（RIFE）
app/jni/compat.cpp   NDK libc++ 兼容符号
```

---

## 已知限制

- 仅支持 **arm64-v8a**，不支持 32 位与 x86
- 不处理 HDR / 10-bit 视频；音频只直通 AAC
- 输出固定 H.264 + MP4
- 图片超分忽略透明通道（按不透明处理）
- 补帧 240fps 对设备压力较大，建议先用短片段验证

---

## 更新记录

### 1.0

- 补帧完成 9 项收尾：CPU 模式修复、分段与断点续跑、码率参数、4×/8×/240fps 实测、场景切换、VFR、多模型、质量档、任务队列
- 界面：去掉顶部标题栏、设置两栏布局、首页真实最近任务、横竖屏自适应、70% 背景
- 版本号统一为 1.0

---

## 关于

- 作者：北原李依
- 联系 QQ：1437933815
- 官网：Beiyuannet.top

本软件为非商业项目，仅供学习与个人使用。
