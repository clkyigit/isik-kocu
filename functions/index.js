/**
 * NaysPic — kredili yapay zekâ düzenleme sunucusu (Firebase Cloud Functions v2).
 *
 * aiEdit        : 1 kredi düşer, seçilen kişinin bulunduğu kırpılmış bölgeyi Gemini ile düzenler.
 *                 Başarısız olursa kredi iade edilir.
 * redeem        : Play satın alımını Google Play Developer API ile doğrular, krediyi ekler (her satın alma bir kez).
 * balance       : Kredi bakiyesini döndürür.
 * report        : Uygunsuz sonuç bildirimi (Play yapay zekâ içerik politikası).
 * deleteAccount : Hesabı ve kredi kaydını siler.
 *
 * Tüm çağrılar App Check (Play Integrity) ve Google ile giriş gerektirir.
 * Gemini, projenin kendi hizmet hesabıyla Vertex AI üzerinden çağrılır; API anahtarı gerekmez.
 */
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineString } = require("firebase-functions/params");
const admin = require("firebase-admin");
const crypto = require("crypto");

admin.initializeApp();
const db = admin.firestore();

const PACKAGE = "com.clkyigit.nayspic";
const IMAGE_MODEL = defineString("IMAGE_MODEL", { default: "gemini-3.1-flash-image" });
const MODEL_LOCATION = defineString("MODEL_LOCATION", { default: "global" });

/** Play ürün kimliği -> verilen kredi. nayspic_pro tek seferlik hediye kredidir. */
const PRODUCTS = {
  nayspic_credits_3: 3,
  nayspic_credits_10: 10,
  nayspic_credits_30: 30,
  nayspic_credits_100: 100,
  nayspic_pro: 10,
};

const EFFECTS = {
  slim: "Make this person look slimmer, with less body fat",
  full: "Make this person look heavier and fuller-bodied",
  muscular: "Make this person look more muscular and athletic, with defined muscles",
  tall: "Make this person look taller, with longer legs",
  short: "Make this person look shorter",
};
const STRENGTH = {
  light: "very subtly (about 3-5 percent), so the change looks natural and is not obvious",   // Doğal
  medium: "clearly and boldly (about 20-25 percent), an exaggerated but still photorealistic and anatomically plausible change",   // Abartılı
};

const OPTS = {
  region: "europe-west1",
  enforceAppCheck: true,
  memory: "1GiB",
  timeoutSeconds: 120,
  maxInstances: 20,
};

function isAnonymous(req) {
  return !!(req.auth && req.auth.token && req.auth.token.firebase &&
    req.auth.token.firebase.sign_in_provider === "anonymous");
}

/** Hoş geldin kredisi kötüye kullanımına karşı: aynı IP'den günde en çok 3 yeni hesap */
async function welcomeAllowed(req) {
  const ip = (req.rawRequest && (req.rawRequest.headers["x-forwarded-for"] || req.rawRequest.ip)) || "";
  if (!ip) return true;
  const day = new Date().toISOString().slice(0, 10);
  const id = crypto.createHash("sha256").update(String(ip).split(",")[0].trim() + day).digest("hex");
  const ref = db.doc(`welcomeIps/${id}`);
  return db.runTransaction(async (t) => {
    const s = await t.get(ref);
    const n = (s.exists && s.get("n")) || 0;
    if (n >= 3) return false;
    t.set(ref, { n: n + 1, day });
    return true;
  });
}

function uidOf(req) {
  const uid = req.auth && req.auth.uid;
  if (!uid) throw new HttpsError("unauthenticated", "login-required");
  return uid;
}

async function credits(uid) {
  const s = await db.doc(`users/${uid}`).get();
  return (s.exists && s.get("credits")) || 0;
}

/** Yeni hesaba bir kez verilen deneme kredisi */
const WELCOME_CREDITS = 1;

exports.balance = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  const ref = db.doc(`users/${uid}`);
  // İlk açılışta hoş geldin kredisi (hesap başına bir kez)
  const exists = (await ref.get()).exists;
  let welcome = false;
  if (!exists) {
    const give = await welcomeAllowed(req);
    welcome = await db.runTransaction(async (t) => {
      const s = await t.get(ref);
      if (s.exists) return false;
      t.set(ref, {
        credits: give ? WELCOME_CREDITS : 0,
        welcomeGiven: give,
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return give;
    });
  }
  return { credits: await credits(uid), welcome };
});

exports.aiEdit = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  const { image, effect, strength } = req.data || {};
  if (typeof image !== "string" || image.length < 1000 || image.length > 8_000_000) {
    throw new HttpsError("invalid-argument", "image");
  }
  if (!EFFECTS[effect] || !STRENGTH[strength]) throw new HttpsError("invalid-argument", "effect");

  const ref = db.doc(`users/${uid}`);
  // Krediyi ayır
  await db.runTransaction(async (t) => {
    const s = await t.get(ref);
    const c = (s.exists && s.get("credits")) || 0;
    if (c < 1) throw new HttpsError("failed-precondition", "no-credits");
    t.set(ref, { credits: c - 1, updatedAt: admin.firestore.FieldValue.serverTimestamp() }, { merge: true });
  });

  const prompt =
    `Edit this photo. ${EFFECTS[effect]}, ${STRENGTH[strength]}. ` +
    "Only change the body shape of the main person in the center of the image. " +
    "Keep their face, identity, skin tone, hair, clothing, pose and expression the same. " +
    "Keep the exact same framing, camera distance, zoom and crop: do not zoom out, do not extend the canvas and do not add body parts that are not already visible. The person must stay in the same position and size in the frame so the result lines up with the input. " +
    "Do not change any other person. Keep the background, lighting, colors, framing, " +
    "image size and aspect ratio exactly the same. Photorealistic result.";

  try {
    const { GoogleGenAI } = await import("@google/genai");
    const ai = new GoogleGenAI({
      vertexai: true,
      project: process.env.GCLOUD_PROJECT,
      location: MODEL_LOCATION.value(),
    });
    const res = await ai.models.generateContent({
      model: IMAGE_MODEL.value(),
      contents: [{ role: "user", parts: [{ inlineData: { mimeType: "image/jpeg", data: image } }, { text: prompt }] }],
      config: { responseModalities: ["IMAGE"] },
    });
    const parts = (res.candidates && res.candidates[0] && res.candidates[0].content && res.candidates[0].content.parts) || [];
    const img = parts.find((p) => p.inlineData && p.inlineData.data);
    if (!img) throw new HttpsError("aborted", "no-image");

    const use = await db.collection("usage").add({
      uid, effect, strength, at: admin.firestore.FieldValue.serverTimestamp(),
    });
    return { image: img.inlineData.data, mime: img.inlineData.mimeType || "image/png", editId: use.id, credits: await credits(uid) };
  } catch (e) {
    // Başarısız düzenleme: krediyi iade et
    await ref.set({ credits: admin.firestore.FieldValue.increment(1) }, { merge: true });
    console.error("aiEdit failed", e);
    if (e instanceof HttpsError) throw e;
    throw new HttpsError("internal", "edit-failed");
  }
});

// Uygulama YZ sonucunu fotoğrafa oturtamadığında (kadraj değişmişse) krediyi iade eder.
// Kötüye kullanıma karşı: yalnızca kendi düzenlemen, 15 dk içinde, bir kez ve günde en çok 5 iade.
exports.refund = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  const { editId } = req.data || {};
  if (typeof editId !== "string" || editId.length < 5 || editId.length > 64) throw new HttpsError("invalid-argument", "edit");
  const useRef = db.doc(`usage/${editId}`);
  const ref = db.doc(`users/${uid}`);
  const day = new Date().toISOString().slice(0, 10);
  const ok = await db.runTransaction(async (t) => {
    const u = await t.get(useRef);
    if (!u.exists || u.get("uid") !== uid || u.get("refunded")) return false;
    const at = u.get("at");
    if (!at || Date.now() - at.toMillis() > 15 * 60 * 1000) return false;
    const s = await t.get(ref);
    const sameDay = s.exists && s.get("refundDay") === day;
    const n = sameDay ? (s.get("refundCount") || 0) : 0;
    if (n >= 5) return false;
    t.update(useRef, { refunded: true });
    t.set(ref, {
      credits: admin.firestore.FieldValue.increment(1),
      refundDay: day, refundCount: n + 1,
    }, { merge: true });
    return true;
  });
  return { refunded: ok, credits: await credits(uid) };
});

exports.redeem = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  // Satın alınan krediler kaybolmasın diye yalnızca Google hesabı bağlı kullanıcıya yüklenir
  if (isAnonymous(req)) throw new HttpsError("failed-precondition", "link-required");
  const { productId, token } = req.data || {};
  if (!PRODUCTS[productId] || typeof token !== "string" || token.length < 10) {
    throw new HttpsError("invalid-argument", "product");
  }

  const { google } = require("googleapis");
  const auth = new google.auth.GoogleAuth({ scopes: ["https://www.googleapis.com/auth/androidpublisher"] });
  const publisher = google.androidpublisher({ version: "v3", auth });
  let purchase;
  try {
    purchase = (await publisher.purchases.products.get({ packageName: PACKAGE, productId, token })).data;
  } catch (e) {
    console.error("verify failed", e.message);
    throw new HttpsError("permission-denied", "verify-failed");
  }
  if (purchase.purchaseState !== 0) throw new HttpsError("failed-precondition", "not-purchased");

  const tokenId = crypto.createHash("sha256").update(token).digest("hex");
  const tokRef = db.doc(`tokens/${tokenId}`);
  const ref = db.doc(`users/${uid}`);
  const granted = await db.runTransaction(async (t) => {
    const tok = await t.get(tokRef);
    if (tok.exists) return false; // bu satın alma daha önce kullanıldı
    const s = await t.get(ref);
    const c = (s.exists && s.get("credits")) || 0;
    t.set(tokRef, { uid, productId, at: admin.firestore.FieldValue.serverTimestamp() });
    t.set(ref, { credits: c + PRODUCTS[productId], updatedAt: admin.firestore.FieldValue.serverTimestamp() }, { merge: true });
    return true;
  });
  return { granted, credits: await credits(uid) };
});

/**
 * Misafir hesap, zaten var olan bir Google hesabına geçerken kalan kredileri taşır.
 * fromToken: misafir hesabın kimlik jetonu (sahipliğini kanıtlar).
 */
exports.merge = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  if (isAnonymous(req)) throw new HttpsError("failed-precondition", "link-required");
  const { fromToken } = req.data || {};
  if (typeof fromToken !== "string") throw new HttpsError("invalid-argument", "token");
  let decoded;
  try {
    decoded = await admin.auth().verifyIdToken(fromToken);
  } catch (e) {
    throw new HttpsError("permission-denied", "bad-token");
  }
  if (decoded.firebase.sign_in_provider !== "anonymous" || decoded.uid === uid) return { credits: await credits(uid) };
  const from = db.doc(`users/${decoded.uid}`);
  const to = db.doc(`users/${uid}`);
  await db.runTransaction(async (t) => {
    const a = await t.get(from);
    const b = await t.get(to);
    const moved = (a.exists && a.get("credits")) || 0;
    if (moved > 0) {
      const c = (b.exists && b.get("credits")) || 0;
      t.set(to, { credits: c + moved, updatedAt: admin.firestore.FieldValue.serverTimestamp() }, { merge: true });
    }
    if (a.exists) t.delete(from);
  });
  await admin.auth().deleteUser(decoded.uid).catch(() => {});
  return { credits: await credits(uid) };
});

exports.report = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  const { reason, effect } = req.data || {};
  await db.collection("reports").add({
    uid,
    reason: String(reason || "").slice(0, 500),
    effect: String(effect || "").slice(0, 20),
    at: admin.firestore.FieldValue.serverTimestamp(),
  });
  return { ok: true };
});

exports.deleteAccount = onCall(OPTS, async (req) => {
  const uid = uidOf(req);
  await db.doc(`users/${uid}`).delete().catch(() => {});
  await admin.auth().deleteUser(uid).catch(() => {});
  return { ok: true };
});
