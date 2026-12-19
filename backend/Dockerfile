FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
ENV TZ=Asia/Shanghai
# 内置免费本地 PDF OCR 引擎（OCRmyPDF + Tesseract 中英文语言包 + qpdf 自动线性化），将扫描版 PDF 转为双层可搜索且支持首屏秒开的 PDF
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
       ocrmypdf \
       qpdf \
       tesseract-ocr \
       tesseract-ocr-chi-sim \
       tesseract-ocr-eng \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /workspace/target/ai-learning-assistant-backend-1.0.0.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
