importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-app-compat.js");
importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-messaging-compat.js");

firebase.initializeApp({
  apiKey: "AIzaSyDH055Cqyc7dZtyxQ0DHRuXFlS-61FXjN4",
  authDomain: "elite-ff-tournaments01.firebaseapp.com",
  projectId: "elite-ff-tournaments01",
  storageBucket: "elite-ff-tournaments01.firebasestorage.app",
  messagingSenderId: "1024385083938",
  appId: "1:1024385083938:web:76cecdcd53fddc1689387b"
});

self.addEventListener("install", event => event.waitUntil(self.skipWaiting()));
self.addEventListener("activate", event => event.waitUntil(self.clients.claim()));

const messaging = firebase.messaging();
messaging.onBackgroundMessage(payload => {
  const title = payload.data?.title || payload.notification?.title || "ESPORTIX Admin";
  const body = payload.data?.body || payload.notification?.body || "A new payment request arrived.";
  self.registration.showNotification(title, {
    body,
    icon: "/app-icon.svg",
    badge: "/app-icon.svg",
    data: payload.data || {}
  });
});

self.addEventListener("notificationclick", event => {
  event.notification.close();
  const target = event.notification.data?.url || "/";
  event.waitUntil(clients.openWindow(target));
});
