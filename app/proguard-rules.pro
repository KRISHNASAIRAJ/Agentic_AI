# R8 rules for Jupiter Connect.
# Compose, AndroidX, activity, lifecycle, fragment and osmdroid are consumed as
# libraries; anything reflective inside them is covered by their own rules or
# the platform classes (which R8 never renames).

# Enum constants are persisted by name (signal side/colour/source/movement in
# the JSON backup and CSV export, verification status in prefs) and parsed back
# with valueOf(). Keep the constant names of every app enum.
-keepclassmembers enum com.jupiterconnect.** { *; }

# Crashes are written to a rider-visible log; keep line numbers so a stack
# trace is readable. The full mapping.txt is archived for deobfuscation.
-keepattributes SourceFile,LineNumberTable
