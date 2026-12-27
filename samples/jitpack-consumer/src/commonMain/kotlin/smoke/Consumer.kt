package smoke

fun greeting(config: Greeting = GreetingValues.config): String = config.text
