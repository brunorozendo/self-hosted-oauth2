FROM nginx:alpine

# HTTPS on 8631; the certificate is mounted at /etc/nginx/certs by docker-compose.yml
COPY nginx.conf /etc/nginx/conf.d/default.conf

# The static site: login page, dashboard, JS, CSS
COPY src/ /usr/share/nginx/html/

EXPOSE 8631

CMD ["nginx", "-g", "daemon off;"]
