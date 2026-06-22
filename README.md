# report-export-service

docker compose up -d                       # Postgres + LocalStack (S3)
mvn spring-boot:run -Dspring-boot.run.profiles=local
`POST /api/admin/reports/daily?date=2026-06-14`