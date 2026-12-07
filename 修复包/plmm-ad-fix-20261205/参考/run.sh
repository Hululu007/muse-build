#!/bin/bash
# run.sh <base|new> <listfile>
W=~/workspace/musetv/plmmfix; J=~/workspace/tools/jdk/jdk-17.0.21.1+2/bin; O=$W/h/out-$1
rm -rf $O; mkdir -p $O
$J/javac -encoding UTF-8 -nowarn -d $O $(find $W/h/stub -name '*.java') $W/$1/HlsAdsParser.java $W/h/Runner.java 2>&1 | grep -v '^Note' 
$J/java -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8 -cp $O ${LOG:+-Dhlslog=true} Runner $2
