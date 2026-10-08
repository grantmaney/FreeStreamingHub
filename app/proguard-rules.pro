# R8 rules for release builds.

# Keep Kotlin standard library classes in their own packages (under their real names).
# R8 was moving a renamed kotlin.text class into the default package while its parent class
# is package-private, which crashed the release app at start-up with IllegalAccessError.
# Shrinking and optimizing still apply; only renaming/repackaging is turned off for these.
-keep,allowshrinking,allowoptimization class kotlin.** { *; }
