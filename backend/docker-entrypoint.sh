#!/bin/sh
# Starts the backend trusting the local CA.
#
# The backend is itself an HTTPS *client* of Keycloak: at startup it downloads
# https://local.auth.brunorozendo.dev:8443/realms/oauth2-example/.well-known/openid-configuration,
# and after each login it POSTs the code to Keycloak's token endpoint. Java
# checks Keycloak's certificate against its own trust store, not your machine's,
# so trusting the CA in your OS or browser is not enough here.
#
# We copy Java's default trust store, add the local CA to the copy, and point the
# JVM at it. With an IdP that has a public certificate you would not need this.
set -eu

cp "$JAVA_HOME/lib/security/cacerts" /tmp/cacerts
keytool -importcert -noprompt -alias oauth2-example-local-ca \
  -file /ca/ca.crt -keystore /tmp/cacerts -storepass changeit

exec java -Djavax.net.ssl.trustStore=/tmp/cacerts -Djavax.net.ssl.trustStorePassword=changeit \
  -jar /app/app.jar
