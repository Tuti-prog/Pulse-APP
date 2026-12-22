// Configuración de Firebase para Pulso Web / PWA (iPhone y navegadores).
// 1) En Firebase Console (gen-lang-client-0146076987) -> Configuración del proyecto -> Tus apps:
//    crea una app Web (ícono </>) y pega aquí su "appId" (y "apiKey" si fuera distinta).
// 2) En Authentication -> Configuración -> Dominios autorizados:
//    agrega "tuti-prog.github.io".
export const FIREBASE_CONFIG = {
  apiKey: "AIzaSyCjTH9S5h2eSr-k8DwEg7ITzEb33DGrsK8",
  authDomain: "gen-lang-client-0146076987.firebaseapp.com",
  projectId: "gen-lang-client-0146076987",
  storageBucket: "gen-lang-client-0146076987.firebasestorage.app",
  messagingSenderId: "495086430801",
  appId: "", // <-- Pega aquí el appId Web (ej. "1:495086430801:web:xxxxxxxxxxxx")
};

// Misma base de datos Firestore que utiliza la app de Android para sincronizar tus datos en vivo.
export const FIRESTORE_DATABASE_ID = "ai-studio-android-pulso-d2bd2614-f1a3-4491-8740-fa44c7ea9074";
