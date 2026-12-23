const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users are completely blocked", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("posts").where("visibility", "==", "PUBLIC").get());
  await assertFails(unauthDb.collection("users").where("publicProfile", "==", true).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "أحمد",
      handle: "@ahmed",
      handleLower: "@ahmed",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("User profile creation enforces @handle without spaces and isolates updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  // Reject handle without @
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "سارة محمد",
      handle: "sara_99",
      handleLower: "sara_99",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject handle with spaces
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "سارة محمد",
      handle: "@sara 99",
      handleLower: "@sara 99",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject shadow/ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "سارة محمد",
      handle: "@sara_99",
      handleLower: "@sara_99",
      publicProfile: true,
      isAdmin: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid profile create succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "سارة محمد",
      handle: "@sara_99",
      handleLower: "@sara_99",
      bio: "مهتمة بالقراءة والكتب",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Directory query matching Kotlin repository succeeds
  await assertSucceeds(aliceDb.collection("users").where("publicProfile", "==", true).get());
  // Unfiltered directory query fails
  await assertFails(aliceDb.collection("users").get());
});

test("Public book posts, comments, atomic likes, follows, notifications, and collections work with strict isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const t0 = new Date(Date.now() - 10000);
  const t1 = new Date(Date.now() - 2000);

  // Seed both user profiles
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "علي حسين",
      handle: "@ali_iq",
      handleLower: "@ali_iq",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "نور الهدى",
      handle: "@noor_sci",
      handleLower: "@noor_sci",
      publicProfile: true,
      followersCount: 0,
      followingCount: 0,
      postsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Before admin is claimed, Bob cannot publish
  const postId = "post_1";
  await assertFails(
    bobDb.collection("posts").doc(postId).set({
      authorId: BOB_UID,
      publisherName: "نور الهدى",
      publisherHandle: "@noor_sci",
      title: "محاولة نشر",
      bookAuthor: "مؤلف",
      category: "العلوم والفيزياء",
      synopsis: "لا يجب السماح بالنشر لغير المسؤول.",
      attachmentType: "IMAGE",
      previewBase64: "AAAAABBBBBCCCCC",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Alice claims admin atomically with NEMO_7780
  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("library_admin_claims").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  claimBatch.set(aliceDb.collection("library_admins").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    activatedAt: t0,
  });
  await assertSucceeds(claimBatch.commit());

  // Alice publishes a public book post
  await assertSucceeds(
    aliceDb.collection("posts").doc(postId).set({
      authorId: ALICE_UID,
      publisherName: "علي حسين",
      publisherHandle: "@ali_iq",
      title: "الفيزياء الحديثة",
      bookAuthor: "د. مصطفى محمود",
      category: "العلوم والفيزياء",
      synopsis: "شرح مبسط لمفاهيم الفيزياء الحديثة.",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      pdfFileName: "modern_physics.pdf",
      pdfPageCount: 24,
      pdfChunkCount: 1,
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Bob can query public feed
  await assertSucceeds(bobDb.collection("posts").where("visibility", "==", "PUBLIC").get());
  // Unfiltered posts query fails
  await assertFails(bobDb.collection("posts").get());

  // Bob cannot edit Alice's post title
  await assertFails(
    bobDb.collection("posts").doc(postId).update({
      title: "تم التعديل",
      updatedAt: t1,
    })
  );

  // Bob likes Alice's post atomically via batch
  const likeBatch = bobDb.batch();
  likeBatch.set(bobDb.collection("post_likes").doc(`${postId}_${BOB_UID}`), {
    postId,
    userId: BOB_UID,
    createdAt: t1,
  });
  likeBatch.update(bobDb.collection("posts").doc(postId), {
    likesCount: 1,
    updatedAt: t1,
  });
  await assertSucceeds(likeBatch.commit());

  // Bob sends LIKE notification to Alice
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").set({
      recipientId: ALICE_UID,
      actorId: BOB_UID,
      actorName: "نور الهدى",
      actorHandle: "@noor_sci",
      type: "LIKE",
      postId,
      postTitle: "الفيزياء الحديثة",
      readStatus: false,
      createdAt: t1,
    })
  );

  // Bob CANNOT read Alice's notifications
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("notifications").get());
  // Alice CAN read and mark her notification read
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("notifications").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").update({
      readStatus: true,
    })
  );

  // Bob adds a comment and increments commentsCount
  await assertSucceeds(
    bobDb.collection("posts").doc(postId).collection("comments").doc("comm_1").set({
      postId,
      authorId: BOB_UID,
      authorName: "نور الهدى",
      authorHandle: "@noor_sci",
      text: "كتاب ممتاز ومفيد جداً!",
      createdAt: t1,
    })
  );
  await assertSucceeds(
    bobDb.collection("posts").doc(postId).collection("comments").where("postId", "==", postId).get()
  );

  // Bob follows Alice atomically
  const followBatch = bobDb.batch();
  followBatch.set(bobDb.collection("follows").doc(`${BOB_UID}_${ALICE_UID}`), {
    followerId: BOB_UID,
    targetId: ALICE_UID,
    createdAt: t1,
  });
  followBatch.update(bobDb.collection("users").doc(ALICE_UID), {
    followersCount: 1,
    updatedAt: t1,
  });
  await assertSucceeds(followBatch.commit());

  // Bob creates a custom collection ("قوائمي") and Alice cannot read it
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).collection("collections").doc("col_1").set({
      userId: BOB_UID,
      name: "مفضلات الفيزياء",
      interestCategory: "العلوم والفيزياء",
      description: "كتب للمراجعة النهائية",
      postIds: [postId],
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("collections").get());
  await assertSucceeds(bobDb.collection("users").doc(BOB_UID).collection("collections").get());
});

test("External large book PDF link and multi-chunk PDF validation work as expected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const t0 = new Date(Date.now() - 5000);

  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("library_admin_claims").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  claimBatch.set(aliceDb.collection("library_admins").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    activatedAt: t0,
  });
  await assertSucceeds(claimBatch.commit());

  // Valid Google Drive PDF post with driveFileId and fileSizeBytes
  await assertSucceeds(
    aliceDb.collection("posts").doc("post_ext_1").set({
      authorId: ALICE_UID,
      publisherName: "علي حسين",
      publisherHandle: "@ali_iq",
      title: "موسوعة الرياضيات الكبرى",
      bookAuthor: "د. طارق",
      category: "الرياضيات",
      synopsis: "كتاب مرجعي ضخم بحجم 500 ميجابايت عبر Google Drive.",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      pdfFileName: "math_encyclopedia.pdf",
      pdfPageCount: 620,
      pdfChunkCount: 0,
      driveFileId: "1A2b3C_exampleDriveId-99",
      fileSizeBytes: 524288000,
      externalPdfUrl: "https://drive.google.com/file/d/1A2b3C_exampleDriveId-99/view",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Invalid non-http scheme rejected
  await assertFails(
    aliceDb.collection("posts").doc("post_ext_bad").set({
      authorId: ALICE_UID,
      publisherName: "علي حسين",
      publisherHandle: "@ali_iq",
      title: "موسوعة",
      bookAuthor: "د. طارق",
      category: "الرياضيات",
      synopsis: "نبذة",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      externalPdfUrl: "javascript:alert(1)",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Valid chunk index 280 (supports 150MB PDFs/DjVu) succeeds
  await assertSucceeds(
    aliceDb.collection("post_attachments").doc("post_ext_1").collection("chunks").doc("chunk_280").set({
      postId: "post_ext_1",
      authorId: ALICE_UID,
      chunkIndex: 280,
      dataBase64: "AAAAABBBBB",
      createdAt: t0,
    })
  );

  // Out-of-bounds chunk index 320 rejected
  await assertFails(
    aliceDb.collection("post_attachments").doc("post_ext_1").collection("chunks").doc("chunk_320").set({
      postId: "post_ext_1",
      authorId: ALICE_UID,
      chunkIndex: 320,
      dataBase64: "AAAAABBBBB",
      createdAt: t0,
    })
  );
});

test("Multiple admins can activate independently with NEMO_7780 while secret stays opaque and non-admins are blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t0 = new Date(Date.now() - 5000);

  // Wrong code rejected
  const wrongBatch = bobDb.batch();
  wrongBatch.set(bobDb.collection("library_admin_claims").doc(BOB_UID), {
    adminUid: BOB_UID,
    secretCode: "WRONG_1234",
    createdAt: t0,
  });
  wrongBatch.set(bobDb.collection("library_admins").doc(BOB_UID), {
    adminUid: BOB_UID,
    activatedAt: t0,
  });
  await assertFails(wrongBatch.commit());

  // Direct admin write without secret claim rejected
  await assertFails(
    bobDb.collection("library_admins").doc(BOB_UID).set({
      adminUid: BOB_UID,
      activatedAt: t0,
    })
  );

  // Alice claims admin cleanly with NEMO_7780
  const aliceClaim = aliceDb.batch();
  aliceClaim.set(aliceDb.collection("library_admin_claims").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  aliceClaim.set(aliceDb.collection("library_admins").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    activatedAt: t0,
  });
  await assertSucceeds(aliceClaim.commit());

  // Bob ALSO claims admin independently with NEMO_7780 (multiple admins supported)
  const bobClaim = bobDb.batch();
  bobClaim.set(bobDb.collection("library_admin_claims").doc(BOB_UID), {
    adminUid: BOB_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  bobClaim.set(bobDb.collection("library_admins").doc(BOB_UID), {
    adminUid: BOB_UID,
    activatedAt: t0,
  });
  await assertSucceeds(bobClaim.commit());

  // Secret claims cannot be read by anyone (prevents code leak)
  await assertFails(aliceDb.collection("library_admin_claims").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("library_admin_claims").doc(ALICE_UID).get());
  await assertFails(charlieDb.collection("library_admin_claims").doc(ALICE_UID).get());

  // Users cannot list or read other users' admin docs
  await assertFails(charlieDb.collection("library_admins").get());
  await assertFails(charlieDb.collection("library_admins").doc(ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("library_admins").doc(ALICE_UID).get());
  await assertSucceeds(bobDb.collection("library_admins").doc(BOB_UID).get());

  // Bob cannot spoof another user's UID when claiming admin
  const spoofBatch = bobDb.batch();
  spoofBatch.set(bobDb.collection("library_admin_claims").doc(CHARLIE_UID), {
    adminUid: CHARLIE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  spoofBatch.set(bobDb.collection("library_admins").doc(CHARLIE_UID), {
    adminUid: CHARLIE_UID,
    activatedAt: t0,
  });
  await assertFails(spoofBatch.commit());

  // Bob (second admin) can publish posts
  await assertSucceeds(
    bobDb.collection("posts").doc("bob_admin_post").set({
      authorId: BOB_UID,
      publisherName: "نور الهدى",
      publisherHandle: "@noor_sci",
      title: "كتاب أدمن ثاني",
      bookAuthor: "مؤلف",
      category: "الرياضيات",
      synopsis: "منشور من مسؤول ثاني عبر الدرايف",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      driveFileId: "1BobDriveBookId_12345",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Charlie (non-admin) is STILL blocked from publishing posts or chunks
  await assertFails(
    charlieDb.collection("posts").doc("charlie_post").set({
      authorId: CHARLIE_UID,
      publisherName: "تشارلي",
      publisherHandle: "@charlie",
      title: "كتاب غير مصرح",
      bookAuthor: "مؤلف",
      category: "الرياضيات",
      synopsis: "محاولة نشر",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertFails(
    charlieDb.collection("post_attachments").doc("charlie_post").collection("chunks").doc("chunk_0").set({
      postId: "charlie_post",
      authorId: CHARLIE_UID,
      chunkIndex: 0,
      dataBase64: "AAAAABBBBB",
      createdAt: t0,
    })
  );

  // Charlie cannot delete Bob's admin status
  await assertFails(charlieDb.collection("library_admins").doc(BOB_UID).delete());

  // Bob resigns cleanly by deleting own library_admins and library_admin_claims docs
  const resignBatch = bobDb.batch();
  resignBatch.delete(bobDb.collection("library_admins").doc(BOB_UID));
  resignBatch.delete(bobDb.collection("library_admin_claims").doc(BOB_UID));
  await assertSucceeds(resignBatch.commit());

  // After resigning, Bob can no longer publish posts
  await assertFails(
    bobDb.collection("posts").doc("bob_after_resign").set({
      authorId: BOB_UID,
      publisherName: "نور الهدى",
      publisherHandle: "@noor_sci",
      title: "كتاب بعد الاستقالة",
      bookAuthor: "مؤلف",
      category: "الرياضيات",
      synopsis: "لا يجب السماح بعد الاستقالة",
      attachmentType: "PDF",
      previewBase64: "AAAAABBBBBCCCCC",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Bob can re-claim admin later with NEMO_7780
  const reClaim = bobDb.batch();
  reClaim.set(bobDb.collection("library_admin_claims").doc(BOB_UID), {
    adminUid: BOB_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  reClaim.set(bobDb.collection("library_admins").doc(BOB_UID), {
    adminUid: BOB_UID,
    activatedAt: t0,
  });
  await assertSucceeds(reClaim.commit());
});

test("Activity videos allow admin upload/delete while regular users (manuals) can watch and like", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t0 = new Date(Date.now() - 8000);
  const t1 = new Date(Date.now() - 2000);

  // Alice activates admin
  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("library_admin_claims").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  claimBatch.set(aliceDb.collection("library_admins").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    activatedAt: t0,
  });
  await assertSucceeds(claimBatch.commit());

  // Regular user Charlie CANNOT publish or upload activity video chunks
  await assertFails(
    charlieDb.collection("activity_videos").doc("act_1").set({
      authorId: CHARLIE_UID,
      publisherName: "تشارلي",
      publisherHandle: "@charlie",
      title: "نشاط غير مصرح",
      description: "وصف النشاط",
      activityTag: "ورش عمل",
      thumbnailBase64: "AAAAABBBBBCCCCC",
      visibility: "PUBLIC",
      likesCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertFails(
    charlieDb.collection("activity_chunks").doc("act_1").collection("chunks").doc("chunk_0").set({
      activityId: "act_1",
      authorId: CHARLIE_UID,
      chunkIndex: 0,
      dataBase64: "AAAAABBBBB",
      createdAt: t0,
    })
  );

  // Admin Alice uploads activity video chunk & publishes activity_videos doc
  await assertSucceeds(
    aliceDb.collection("activity_chunks").doc("act_1").collection("chunks").doc("chunk_0").set({
      activityId: "act_1",
      authorId: ALICE_UID,
      chunkIndex: 0,
      dataBase64: "AAAAABBBBB",
      createdAt: t0,
    })
  );
  await assertSucceeds(
    aliceDb.collection("activity_videos").doc("act_1").set({
      authorId: ALICE_UID,
      publisherName: "علي حسين",
      publisherHandle: "@ali_iq",
      title: "معرض الكتاب السنوي في مكتبتي",
      description: "لقطات من فعالية القراءة الجماعية وتكريم الطلبة المتميزين.",
      activityTag: "معارض",
      thumbnailBase64: "AAAAABBBBBCCCCC",
      videoFileName: "book_fair_2026.mp4",
      durationSeconds: 145,
      videoChunkCount: 1,
      fileSizeBytes: 4200000,
      visibility: "PUBLIC",
      likesCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Regular user Charlie CAN watch (list public activities & read video chunks) and react
  await assertSucceeds(charlieDb.collection("activity_videos").where("visibility", "==", "PUBLIC").get());
  await assertSucceeds(charlieDb.collection("activity_chunks").doc("act_1").collection("chunks").where("activityId", "==", "act_1").get());
  await assertFails(charlieDb.collection("activity_videos").get());

  const likeBatch = charlieDb.batch();
  likeBatch.set(charlieDb.collection("activity_likes").doc(`act_1_${CHARLIE_UID}`), {
    activityId: "act_1",
    userId: CHARLIE_UID,
    createdAt: t1,
  });
  likeBatch.update(charlieDb.collection("activity_videos").doc("act_1"), {
    likesCount: 1,
    updatedAt: t1,
  });
  await assertSucceeds(likeBatch.commit());

  // Regular user Charlie CANNOT delete admin's activity video, while Admin Alice CAN
  await assertFails(charlieDb.collection("activity_videos").doc("act_1").delete());
  await assertSucceeds(aliceDb.collection("activity_videos").doc("act_1").delete());
});

test("IMADEV activates developer with exclusive 7780 code while normal users get immutable 5-digit codes and private chats", async () => {
  const devDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t0 = new Date(Date.now() - 8000);
  const t1 = new Date(Date.now() - 2000);

  // Create Alice & Bob profiles atomically with random 5-digit chat codes
  const aliceCreate = devDb.batch();
  aliceCreate.set(devDb.collection("chat_codes").doc("45123"), {
    userId: ALICE_UID,
    displayName: "المطور",
    handle: "@dev_ali",
    chatCode: "45123",
    createdAt: t0,
  });
  aliceCreate.set(devDb.collection("users").doc(ALICE_UID), {
    userId: ALICE_UID,
    displayName: "المطور",
    handle: "@dev_ali",
    handleLower: "@dev_ali",
    publicProfile: true,
    followersCount: 0,
    followingCount: 0,
    postsCount: 0,
    chatCode: "45123",
    developerAccount: false,
    publisherAccount: false,
    booksReadCount: 0,
    totalReadingSeconds: 0,
    customBadges: [],
    createdAt: t0,
    updatedAt: t0,
  });
  await assertSucceeds(aliceCreate.commit());

  const bobCreate = bobDb.batch();
  bobCreate.set(bobDb.collection("chat_codes").doc("67890"), {
    userId: BOB_UID,
    displayName: "نور",
    handle: "@noor",
    chatCode: "67890",
    createdAt: t0,
  });
  bobCreate.set(bobDb.collection("users").doc(BOB_UID), {
    userId: BOB_UID,
    displayName: "نور",
    handle: "@noor",
    handleLower: "@noor",
    publicProfile: true,
    followersCount: 0,
    followingCount: 0,
    postsCount: 0,
    chatCode: "67890",
    developerAccount: false,
    publisherAccount: false,
    booksReadCount: 0,
    totalReadingSeconds: 0,
    customBadges: [],
    createdAt: t0,
    updatedAt: t0,
  });
  await assertSucceeds(bobCreate.commit());

  // Listing chat_codes directory is forbidden (lookup by exact code get-only)
  await assertFails(bobDb.collection("chat_codes").get());
  await assertSucceeds(bobDb.collection("chat_codes").doc("45123").get());

  // Normal user Bob CANNOT claim reserved 7780 code without IMADEV developer claim
  await assertFails(
    bobDb.collection("chat_codes").doc("7780").set({
      userId: BOB_UID,
      displayName: "نور",
      handle: "@noor",
      chatCode: "7780",
      createdAt: t0,
    })
  );

  // Wrong developer secret code fails
  const wrongDevBatch = bobDb.batch();
  wrongDevBatch.set(bobDb.collection("developer_claims").doc(BOB_UID), {
    devUid: BOB_UID,
    secretCode: "WRONG",
    createdAt: t0,
  });
  wrongDevBatch.set(bobDb.collection("developers").doc(BOB_UID), {
    devUid: BOB_UID,
    activatedAt: t0,
  });
  await assertFails(wrongDevBatch.commit());

  // Alice activates Developer role + reserved 7780 code atomically with IMADEV
  const devBatch = devDb.batch();
  devBatch.set(devDb.collection("developer_claims").doc(ALICE_UID), {
    devUid: ALICE_UID,
    secretCode: "IMADEV",
    createdAt: t1,
  });
  devBatch.set(devDb.collection("developers").doc(ALICE_UID), {
    devUid: ALICE_UID,
    activatedAt: t1,
  });
  devBatch.set(devDb.collection("chat_codes").doc("7780"), {
    userId: ALICE_UID,
    displayName: "المطور",
    handle: "@dev_ali",
    chatCode: "7780",
    createdAt: t1,
  });
  devBatch.update(devDb.collection("users").doc(ALICE_UID), {
    developerAccount: true,
    chatCode: "7780",
    updatedAt: t1,
  });
  await assertSucceeds(devBatch.commit());

  // developer_claims stays completely unreadable
  await assertFails(devDb.collection("developer_claims").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("developer_claims").doc(ALICE_UID).get());

  // Bob CANNOT award custom badges to himself or others
  const whiteHatBadge = {
    id: "rare_white_hat",
    label: "IM WHITE HAT ⬜⚪",
    colorHex: "#F8FAFC",
    rare: true,
    awardedBy: ALICE_UID,
  };
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).update({
      customBadges: [whiteHatBadge],
      updatedAt: t1,
    })
  );

  // Verified Developer Alice CAN award IM WHITE HAT and rejects invalid hex colors
  await assertFails(
    devDb.collection("users").doc(BOB_UID).update({
      customBadges: [{ ...whiteHatBadge, colorHex: "NOT_HEX" }],
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    devDb.collection("users").doc(BOB_UID).update({
      customBadges: [whiteHatBadge],
      updatedAt: t1,
    })
  );

  // Reading progress updates are strictly monotonic and bounded
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).update({
      booksReadCount: 1,
      updatedAt: t1,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).update({
      booksReadCount: 5,
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).update({
      totalReadingSeconds: 120,
      updatedAt: t1,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).update({
      totalReadingSeconds: 50,
      updatedAt: t1,
    })
  );

  // Private chat between Alice and Bob is isolated from Charlie
  const chatId = `${ALICE_UID}_${BOB_UID}`;
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).set({
      participants: [ALICE_UID, BOB_UID],
      userAId: ALICE_UID,
      userAName: "المطور",
      userAHandle: "@dev_ali",
      userAChatCode: "7780",
      userBId: BOB_UID,
      userBName: "نور",
      userBHandle: "@noor",
      userBChatCode: "67890",
      lastMessageText: "",
      lastMessageSenderId: "",
      unreadFor: [],
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").set({
      chatId,
      participants: [ALICE_UID, BOB_UID],
      senderId: BOB_UID,
      senderName: "نور",
      senderHandle: "@noor",
      text: "سلام، ممكن ترشح لي كتاب فيزياء؟",
      createdAt: t1,
    })
  );

  // Alice and Bob can read; outsider Charlie is completely blocked
  await assertSucceeds(devDb.collection("chats").doc(chatId).get());
  await assertSucceeds(
    devDb.collection("chats").doc(chatId).collection("messages")
      .where("chatId", "==", chatId)
      .where("participants", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(charlieDb.collection("chats").doc(chatId).get());
  await assertFails(charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").get());
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages")
      .where("chatId", "==", chatId)
      .where("participants", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_spoof").set({
      chatId,
      participants: [ALICE_UID, BOB_UID],
      senderId: CHARLIE_UID,
      senderName: "متطفل",
      senderHandle: "@charlie",
      text: "رسالة متطفلة",
      createdAt: t1,
    })
  );

  // Temporary relay: outsider Charlie CANNOT delete Alice/Bob's message, while recipient Alice CAN delete once saved locally
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").delete()
  );
  await assertSucceeds(
    devDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").delete()
  );
});

test("Threaded comment replies and @mentions pass validation while bad reply IDs fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const t0 = new Date(Date.now() - 8000);
  const t1 = new Date(Date.now() - 2000);

  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("library_admin_claims").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    secretCode: "NEMO_7780",
    createdAt: t0,
  });
  claimBatch.set(aliceDb.collection("library_admins").doc(ALICE_UID), {
    adminUid: ALICE_UID,
    activatedAt: t0,
  });
  await assertSucceeds(claimBatch.commit());

  await assertSucceeds(
    aliceDb.collection("posts").doc("p_thread").set({
      authorId: ALICE_UID,
      publisherName: "علي",
      publisherHandle: "@ali",
      title: "كتاب التاريخ",
      bookAuthor: "مؤلف",
      category: "التاريخ والجغرافيا",
      synopsis: "نبذة عن الكتاب",
      attachmentType: "IMAGE",
      previewBase64: "AAAAABBBBBCCCCC",
      visibility: "PUBLIC",
      likesCount: 0,
      commentsCount: 0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  await assertSucceeds(
    bobDb.collection("posts").doc("p_thread").collection("comments").doc("c_reply").set({
      postId: "p_thread",
      authorId: BOB_UID,
      authorName: "نور",
      authorHandle: "@noor",
      text: "شكراً @ali على الكتاب!",
      parentCommentId: "c_root",
      replyToAuthorId: ALICE_UID,
      replyToAuthorName: "علي",
      replyToAuthorHandle: "@ali",
      mentions: ["@ali"],
      createdAt: t1,
    })
  );

  await assertFails(
    bobDb.collection("posts").doc("p_thread").collection("comments").doc("c_bad").set({
      postId: "p_thread",
      authorId: BOB_UID,
      authorName: "نور",
      authorHandle: "@noor",
      text: "رد غير صالح",
      parentCommentId: "bad id with spaces",
      createdAt: t1,
    })
  );
});

test("Public groups support creator creation, public listing, atomic join/leave, messages, and creator/dev-only delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t0 = new Date(Date.now() - 8000);
  const t1 = new Date(Date.now() - 2000);

  // Reject creating a group with spoofed initial memberCount > 1
  await assertFails(
    aliceDb.collection("public_groups").doc("grp_bad").set({
      name: "مجموعة مخالفة",
      description: "وصف",
      topic: "عام",
      creatorId: ALICE_UID,
      creatorName: "علي",
      creatorHandle: "@ali",
      visibility: "PUBLIC",
      memberIds: [ALICE_UID, BOB_UID],
      memberCount: 2,
      lastMessageText: "",
      lastMessageSenderName: "",
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Valid group created by Alice
  await assertSucceeds(
    aliceDb.collection("public_groups").doc("grp_1").set({
      name: "نادي قراء بغداد",
      description: "مناقشة الكتب والروايات الأسبوعية",
      topic: "مناقشة كتب",
      creatorId: ALICE_UID,
      creatorName: "علي",
      creatorHandle: "@ali",
      visibility: "PUBLIC",
      memberIds: [ALICE_UID],
      memberCount: 1,
      lastMessageText: "",
      lastMessageSenderName: "",
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Public filtered query succeeds; unfiltered query fails
  await assertSucceeds(bobDb.collection("public_groups").where("visibility", "==", "PUBLIC").get());
  await assertFails(bobDb.collection("public_groups").get());

  // Bob joins atomically (+1 member)
  await assertSucceeds(
    bobDb.collection("public_groups").doc("grp_1").update({
      memberIds: [ALICE_UID, BOB_UID],
      memberCount: 2,
      updatedAt: t1,
    })
  );

  // Bob sends a group message with shared book preview + 7-day expiresAt TTL and updates lastMessage atomically
  const expiresAt7d = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);
  const msgBatch = bobDb.batch();
  msgBatch.set(
    bobDb.collection("public_groups").doc("grp_1").collection("messages").doc("gm_1"),
    {
      groupId: "grp_1",
      senderId: BOB_UID,
      senderName: "نور",
      senderHandle: "@noor",
      text: "سلام للجميع، أنصح بهذا الكتاب!",
      sharedPostId: "post_1",
      sharedPostTitle: "الفيزياء الحديثة",
      sharedPostAuthor: "د. مصطفى محمود",
      sharedPostAttachmentType: "PDF",
      createdAt: t1,
      expiresAt: expiresAt7d,
    }
  );
  msgBatch.update(bobDb.collection("public_groups").doc("grp_1"), {
    lastMessageText: "📚 الفيزياء الحديثة: سلام للجميع، أنصح بهذا الكتاب!",
    lastMessageSenderName: "نور",
    lastMessageAt: t1,
    updatedAt: t1,
  });
  await assertSucceeds(msgBatch.commit());

  // Reject excessively far-future expiresAt (> 8 days)
  await assertFails(
    bobDb.collection("public_groups").doc("grp_1").collection("messages").doc("gm_bad_ttl").set({
      groupId: "grp_1",
      senderId: BOB_UID,
      senderName: "نور",
      senderHandle: "@noor",
      text: "مدة غير مسموحة",
      createdAt: t1,
      expiresAt: new Date(Date.now() + 30 * 24 * 60 * 60 * 1000),
    })
  );

  // Messages query with groupId filter succeeds
  await assertSucceeds(
    charlieDb.collection("public_groups").doc("grp_1").collection("messages")
      .where("groupId", "==", "grp_1")
      .get()
  );

  // Outsider Charlie CANNOT delete Alice's group
  await assertFails(charlieDb.collection("public_groups").doc("grp_1").delete());

  // Bob leaves cleanly (-1 member)
  await assertSucceeds(
    bobDb.collection("public_groups").doc("grp_1").update({
      memberIds: [ALICE_UID],
      memberCount: 1,
      updatedAt: t1,
    })
  );

  // Creator Alice CAN delete her group
  await assertSucceeds(aliceDb.collection("public_groups").doc("grp_1").delete());
});
