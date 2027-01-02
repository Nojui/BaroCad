#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${NDK:?Set NDK to Android NDK r28c}"
test -e out/BaroCad.apk || { echo 'Build and sign the APK first'; exit 1; }
test -d out/libredwg-0.15 || tar xf third_party/libredwg-0.15.tar.xz -C out
mkdir -p out/test/{testdep,sim,trial}
cd out/test
test -e kit || ln -s ../.. kit
(cd testdep; python3 ../kit/tests/deps.py)
src=$(realpath ../libredwg-0.15)
(
 cd sim
 if [[ ! -e Makefile ]]; then
 CFLAGS="-O1 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections" "$src/configure" --disable-shared --enable-static --disable-write --disable-json --disable-docs --disable-bindings --disable-python --disable-Werror --disable-werror --enable-compile-warnings=no
 fi
 make -C src -j${JOBS:-3}
)
cp "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include/jni.h" sim/
gcc -shared -fPIC -O2 -Isim -Isim/src -I"$src/src" -I"$src/include" kit/tests/bridge.c sim/src/.libs/libredwg.a -lm -o sim/libreadcad.so
gcc -Isim/src -I"$src/src" -I"$src/include" kit/native/reader.c sim/src/.libs/libredwg.a -lm -o reader
./reader kit/assets/demo.dwg trial/demo.dxf
./reader kit/tests/HangulCheck.dwg trial/check.dxf
for v in 2000 2004 2007 2010 2013 2018; do ./reader "$src/test/test-data/example_$v.dwg" "trial/v$v.dxf"; done
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -d trial kit/java/kr/field/viewer/{Cad,Pages,Boundary,Clip}.java kit/tests/{Probe,Stress}.java
java -cp trial kr.field.viewer.Probe trial/*.dxf kit/assets/demo.dxf
java -Xmx256m -cp trial kr.field.viewer.Stress
CP="kit/out/classes:$(printf "%s:" testdep/libs/*.jar):testdep/android-all-14-robolectric-10818077.jar"
mkdir -p testdep/bin
java -m jdk.compiler/com.sun.tools.javac.Main -proc:none -source 8 -target 8 -Xlint:-options -cp "$CP" -d testdep/bin kit/tests/{ScreenTest,PanTest,CacheTest,FieldTest,AboutUiTest,StoreTest,UpgradeTest,RenderModeTest}.java
java -Djava.library.path="$PWD/sim" --add-opens=java.base/java.io=ALL-UNNAMED -Xmx2400m -Drobolectric.offline=true -Drobolectric.dependency.dir="$PWD/testdep" -cp "testdep/bin:$CP" org.junit.runner.JUnitCore kr.field.viewer.ScreenTest kr.field.viewer.PanTest kr.field.viewer.CacheTest kr.field.viewer.FieldTest kr.field.viewer.AboutUiTest kr.field.viewer.StoreTest kr.field.viewer.UpgradeTest kr.field.viewer.RenderModeTest
