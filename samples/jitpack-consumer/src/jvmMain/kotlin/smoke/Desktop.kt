package smoke

fun desktopMessage(
    app: AppConfig = AppConfigValues.config,
    desktop: DesktopConfig = DesktopConfigValues.config,
): String = "${desktop.title}: ${message(app)}"

fun main() {
    check(desktopMessage() == "Desktop: Hello from Pkl")
    check(AppConfigValues.config.id == "jitpack-consumer")
    println("generated-config-ok")
}
