package com.jabka.phoneashost.root

/**
 * Описание одного варианта root-решения. Ни один из проектов не
 * распространяет готовые образы под каждую модель устройства — все трое
 * патчат boot.img именно того устройства/прошивки, с которой скачан
 * исходный образ. Поэтому [RootInstaller] вытягивает boot.img с целевого
 * устройства перед патчингом, а не скачивает что-то "под модель" из сети.
 */
enum class RootMethodId { KERNEL_SU, BAKUSU, KERNEL_SU_NEXT }

data class RootMethod(
    val id: RootMethodId,
    val displayName: String,
    val description: String,
    val updateNote: String,
    val recommended: Boolean,
    val projectUrl: String,
)

object RootMethods {
    val all: List<RootMethod> = listOf(
        RootMethod(
            id = RootMethodId.BAKUSU,
            displayName = "BAKUSU",
            description = "Форк KernelSU с акцентом на стабильность и совместимость.",
            updateNote = "Регулярные обновления — рекомендуется по умолчанию.",
            recommended = true,
            projectUrl = "https://github.com/", // TODO: подставить реальный репозиторий проекта перед сборкой
        ),
        RootMethod(
            id = RootMethodId.KERNEL_SU,
            displayName = "KernelSU",
            description = "Оригинальный проект, систем-less root через модуль ядра.",
            updateNote = "Обновления выходят реже, чем у BAKUSU.",
            recommended = false,
            projectUrl = "https://github.com/tiann/KernelSU",
        ),
        RootMethod(
            id = RootMethodId.KERNEL_SU_NEXT,
            displayName = "KernelSU-Next",
            description = "Активный форк KernelSU с дополнительными функциями.",
            updateNote = "Обновления менее регулярны, чем у BAKUSU.",
            recommended = false,
            projectUrl = "https://github.com/KernelSU-Next/KernelSU-Next",
        ),
    )
}
