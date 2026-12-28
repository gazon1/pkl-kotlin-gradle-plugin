package smoke

public fun message(config: AppConfig = AppConfigValues.config): String = config.message
