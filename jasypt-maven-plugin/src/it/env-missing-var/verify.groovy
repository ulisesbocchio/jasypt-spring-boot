def logText = new File(basedir, 'build.log').getText('UTF-8')
assert logText.contains('Environment variable specified by jasypt.plugin.passwordEnv is not set or is empty') : 'Expected error message for missing passwordEnv environment variable'
