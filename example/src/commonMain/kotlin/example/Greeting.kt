package example

fun greeting(config: AppConfig = AppConfigValues.config): String = config.greeting
