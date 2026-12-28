package smoke

fun message(config: AppConfig = AppConfigValues.config): String = config.message
