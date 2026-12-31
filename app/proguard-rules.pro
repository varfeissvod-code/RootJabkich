# Стандартные R8-правила для защиты кода (обфускация/сжатие) —
# не блокирует работу приложения и не мешает его использованию,
# просто усложняет чтение декомпилированного кода.

# Compose runtime сам предоставляет нужные правила через consumer-rules.pro
# входящих в compose-bom библиотек — дополнительно ничего не требуется.

# Kotlin coroutines: сохраняем служебные поля, которые ищутся рефлексией.
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**

# Наши модели данных (root/усб) не обфусцируем по имени полей — это
# упрощает чтение логов краша, если пользователь пришлёт их разработчику.
-keepclassmembers class com.jabka.phoneashost.root.** { *; }
-keepclassmembers class com.jabka.phoneashost.usb.** { *; }
