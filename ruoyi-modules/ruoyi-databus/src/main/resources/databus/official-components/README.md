# official-components 说明

这里放**官方组件的源码正本**，不是普通静态资源。

## 为什么不放 `src/main/java`

- 本目录**不参与 maven 编译**。后端启动时由 `OfficialComponentInstaller` 扫描
  `classpath*:databus/official-components/*.java`，逐个交给 `JavaSourceCompiler`
  在内存里编译，再按 `@DatabusCmp(code=...)` 写入 / 更新 `databus_component`
  （含 `param_schema` 与连接器依赖）。
- 因此：**改完这里的代码必须重启后端才生效**，不做热更新。
- **不要挪到 `src/main/java`**：那会变成编译期类，失去“源码即配置、启动时重扫”的能力。

## 包名为什么是 `org.dromara.databus.script`

沿用脚本件已有的编译器 / 类加载 / 注册体系，不是笔误。
物理目录与 `package` 声明不一致对 javac 没有影响（javac 只认 `package` 声明），
改包名没有实际收益，还会牵连装载链路，故保持现状。

## 新增 / 修改规则

1. 一个文件一个公开主类，**文件名必须等于主类名**（javac 规矩）。
2. 主类必须标 `@DatabusCmp(code = "...")`，用 `cfg` 指向配置类（通常是内部类 `Cfg`）。
3. 同一个 `code` 只能出现在一个文件里；重复会在启动时 fail-fast。
4. 不要放 `package-info.java`——它同样会被当作组件源码扫描。
5. 源码正文变化会在下次启动时升 `version` 并刷新 schema / 依赖；正文没变则跳过。