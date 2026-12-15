FROM node:22-alpine
WORKDIR /app
COPY shared ./shared
COPY node ./node
WORKDIR /app/node
ENV PORT=8080
EXPOSE 8080
CMD ["node", "server.mjs"]
