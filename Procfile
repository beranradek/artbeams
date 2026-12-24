release: java $JAVA_OPTS -Dspring.profiles.active=prod -jar build/libs/*-SNAPSHOT.jar --migrate-db
web: java $JAVA_OPTS -Dserver.port=$PORT -Dspring.profiles.active=prod -jar build/libs/*-SNAPSHOT.jar
