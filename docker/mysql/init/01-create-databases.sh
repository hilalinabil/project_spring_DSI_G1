#!/bin/bash
# One database per business service, each with its own user that has
# privileges ONLY on its own database. Passwords come from the environment
# (root .env, git-ignored), so nothing secret is committed.
#
# Idempotent (IF NOT EXISTS everywhere). It runs:
#   - on the first start of the mysql container (docker-entrypoint-initdb.d,
#     local socket);
#   - on EVERY `docker compose up`, from the one-shot mysql-init container
#     (MYSQL_HOST=mysql, over TCP), so a volume created by an older version of
#     the stack also gets the databases added since.
set -euo pipefail

: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD is required}"
: "${CUSTOMER_DB_PASSWORD:?CUSTOMER_DB_PASSWORD is required}"
: "${EVENT_DB_PASSWORD:?EVENT_DB_PASSWORD is required}"
: "${BOOKING_DB_PASSWORD:?BOOKING_DB_PASSWORD is required}"
: "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD is required}"
: "${TICKET_DB_PASSWORD:?TICKET_DB_PASSWORD is required}"
: "${NOTIFICATION_DB_PASSWORD:?NOTIFICATION_DB_PASSWORD is required}"

if [[ -n "${MYSQL_HOST:-}" ]]; then
  CONNECT=(--protocol=tcp -h "$MYSQL_HOST")
else
  CONNECT=(--protocol=socket)
fi

mysql "${CONNECT[@]}" -uroot -p"${MYSQL_ROOT_PASSWORD}" <<-SQL
	CREATE DATABASE IF NOT EXISTS customer_db     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
	CREATE DATABASE IF NOT EXISTS event_db        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
	CREATE DATABASE IF NOT EXISTS booking_db      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
	CREATE DATABASE IF NOT EXISTS payment_db      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
	CREATE DATABASE IF NOT EXISTS ticket_db       CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
	CREATE DATABASE IF NOT EXISTS notification_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

	CREATE USER IF NOT EXISTS 'customer_user'@'%'     IDENTIFIED BY '${CUSTOMER_DB_PASSWORD}';
	CREATE USER IF NOT EXISTS 'event_user'@'%'        IDENTIFIED BY '${EVENT_DB_PASSWORD}';
	CREATE USER IF NOT EXISTS 'booking_user'@'%'      IDENTIFIED BY '${BOOKING_DB_PASSWORD}';
	CREATE USER IF NOT EXISTS 'payment_user'@'%'      IDENTIFIED BY '${PAYMENT_DB_PASSWORD}';
	CREATE USER IF NOT EXISTS 'ticket_user'@'%'       IDENTIFIED BY '${TICKET_DB_PASSWORD}';
	CREATE USER IF NOT EXISTS 'notification_user'@'%' IDENTIFIED BY '${NOTIFICATION_DB_PASSWORD}';

	GRANT ALL PRIVILEGES ON customer_db.*     TO 'customer_user'@'%';
	GRANT ALL PRIVILEGES ON event_db.*        TO 'event_user'@'%';
	GRANT ALL PRIVILEGES ON booking_db.*      TO 'booking_user'@'%';
	GRANT ALL PRIVILEGES ON payment_db.*      TO 'payment_user'@'%';
	GRANT ALL PRIVILEGES ON ticket_db.*       TO 'ticket_user'@'%';
	GRANT ALL PRIVILEGES ON notification_db.* TO 'notification_user'@'%';
	FLUSH PRIVILEGES;
SQL
echo "TicketFlow: 6 databases and their users are in place."
