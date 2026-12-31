// Tambahkan path header ini ke Xcode target Build Settings -> Swift Compiler - General ->
// Objective-C Bridging Header, setelah menaruh `smoking_count.h` hasil `blood build --emit-header`
// ke folder include project.
//
// Jika memakai `SmokingCount.xcframework` hasil scripts/build-ios.sh (dengan module map),
// cukup `import SmokingCount` di Swift dan hapus bridging header ini.
#include "smoking_count.h"
