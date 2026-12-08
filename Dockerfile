FROM ghcr.io/ministryofjustice/laa-base-container-images/java:25-corretto-alpine

# The base image runs as appuser by default; switch to root for image setup.
USER root

# Apply security updates and create a service-specific user for the existing deployment UID.
RUN apk update && \
    apk add --no-cache --upgrade openssl busybox zlib && \
    rm -rf /var/cache/apk/* && \
    addgroup --gid 10000 datauserapi && \
    adduser --uid 10000 --ingroup datauserapi --disabled-password --gecos "" datauserapi

# Define a volume to safely store temporary files outside the container layer.
VOLUME /tmp
WORKDIR /app

COPY build/libs/*.jar /app/application.jar

# Set the user to run the application
RUN chown -R datauserapi:datauserapi /app
USER 10000:10000

# Expose the application port
EXPOSE 8080

# Run the application
CMD ["java", "-jar", "application.jar"]
