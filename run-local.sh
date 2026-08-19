#!/bin/sh
set -eu

rm -rf target/classes target/test-classes
mkdir -p target/classes target/test-classes
javac --release 17 -d target/classes $(find src/main/java -name '*.java' -print)
javac --release 17 -cp target/classes -d target/test-classes $(find src/test/java -name '*.java' -print)
java -cp target/classes:target/test-classes dev.infrai.logistics.ShipmentExportServiceTest
exec java -cp target/classes dev.infrai.logistics.LogisticsExportServer
