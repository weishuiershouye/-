# 当前 release 未开启代码压缩；保留规则文件，方便以后开启 R8 时使用。
# kotlinx.serialization 生成的 serializer 会被引用，无需额外 keep。
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
