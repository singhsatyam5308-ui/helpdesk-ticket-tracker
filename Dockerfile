FROM eclipse-temurin:21-jdk
WORKDIR /app
ADD https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.42.0.0/sqlite-jdbc-3.42.0.0.jar sqlite.jar
COPY App.java .
RUN javac -cp sqlite.jar App.java
CMD ["java", "-cp", ".:sqlite.jar", "App"]
