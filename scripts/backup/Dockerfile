FROM postgres:18

RUN apt-get update && apt-get install -y --no-install-recommends age && rm -rf /var/lib/apt/lists/*
COPY backup.sh /usr/local/bin/backup.sh
RUN sed -i 's/\r$//' /usr/local/bin/backup.sh
ENTRYPOINT ["bash", "/usr/local/bin/backup.sh"]
