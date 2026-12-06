importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-app-compat.js");
importScripts("https://www.gstatic.com/firebasejs/10.12.2/firebase-messaging-compat.js");

/* Replace these values after creating the Firebase Web App. */
firebase.initializeApp({
  apiKey: "AIzaSyDH055Cqyc7dZtyxQ0DHRuXFlS-61FXjN4",
  authDomain: "elite-ff-tournaments01.firebaseapp.com",
  projectId: "elite-ff-tournaments01",
  storageBucket: "elite-ff-tournaments01.firebasestorage.app",
  messagingSenderId: "1024385083938",
  appId: "1:1024385083938:web:76cecdcd53fddc1689387b"
});

/* Activate new app versions immediately; keep the Firebase push worker in place. */
self.addEventListener("install", (event) => {
  event.waitUntil(self.skipWaiting());
});
self.addEventListener("activate", (event) => {
  event.waitUntil(self.clients.claim());
});
self.addEventListener("message", (event) => {
  if (event.data && event.data.type === "SKIP_WAITING") self.skipWaiting();
});

const messaging = firebase.messaging();

messaging.onBackgroundMessage((payload) => {
  const title = payload.notification?.title || payload.data?.title || "ESPORTIX";
  const options = {
    body: payload.notification?.body || payload.data?.body || "You have a new notification.",
    icon: "/assets/battle-royale.jpg",
    badge: "/assets/battle-royale.jpg",
    data: payload.data || {}
  };
  self.registration.showNotification(title, options);
});

self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const target = event.notification.data?.url || "/user.html";
  event.waitUntil(clients.openWindow(target));
});


/* Required fetch handler for Android Chrome's PWA installability check.
   Requests continue to the network; Firebase push handling remains unchanged. */
self.addEventListener("fetch", (event) => {
  if (event.request.method !== "GET") return;
  const requestUrl = new URL(event.request.url);
  if (requestUrl.origin !== self.location.origin) return;
  /* Always revalidate app-page navigations so deployed HTML is fresh on next open. */
  if (event.request.mode === "navigate") {
    event.respondWith(fetch(new Request(event.request, { cache: "no-store" })));
    return;
  }
  event.respondWith(fetch(event.request));
});
