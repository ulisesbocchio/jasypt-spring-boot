def lines = new File(basedir, 'build.log').readLines()

assert lines.any { it ==~ /ENC\([A-Za-z0-9+\/=]+\)/ }
assert lines.contains('pinned settings (value)')
