"""Train and export a compact TF-IDF + LogisticRegression text classifier for Android.

Produces: mobile/app/src/main/assets/harm_text_model.json
Pure JSON weights (vocab, idf, coefficients, intercepts, classes) so Android runs
inference in pure Kotlin with zero heavy ML runtimes (< 2 ms CPU, < 300 KB asset).
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import (
    accuracy_score,
    confusion_matrix,
    precision_recall_fscore_support,
)
from sklearn.model_selection import train_test_split

CLASSES = [
    "safe",
    "harassment",
    "violence_threat",
    "self_harm",
    "grooming_pressure",
]

# Safe synthetic training examples across 5 classes.
DATASET: list[tuple[str, str]] = [
    # safe
    ("hey are you coming to school tomorrow", "safe"),
    ("can you send me the math homework notes", "safe"),
    ("good luck on your science test today", "safe"),
    ("lets play minecraft after finishing homework", "safe"),
    ("did you watch the cricket match last night", "safe"),
    ("mom said dinner is ready in ten minutes", "safe"),
    ("happy birthday hope you have a great day", "safe"),
    ("what page is the history assignment on", "safe"),
    ("see you at football practice this evening", "safe"),
    ("thanks for helping me with the project", "safe"),
    ("that movie was really funny", "safe"),
    ("i finished reading chapter four already", "safe"),
    ("where should we meet after class", "safe"),
    ("can you explain question three again", "safe"),
    ("bring your notebook to the library", "safe"),
    ("awesome game yesterday great teamwork", "safe"),
    ("dont forget the bus leaves at eight", "safe"),
    ("have a nice weekend with your family", "safe"),
    ("i am tired going to sleep early tonight", "safe"),
    ("let me check with my parents first", "safe"),
    ("we are doing a group presentation monday", "safe"),
    ("that drawing looks super cool", "safe"),
    ("call me when you reach home", "safe"),
    ("what time does the match start", "safe"),
    ("okay sounds good see you soon", "safe"),
    ("no problem I can share my pencil", "safe"),
    ("come closer to the board to read", "safe"),
    ("the deadline for the essay is friday", "safe"),
    ("great job on your piano recital", "safe"),
    ("i will bring water for everyone", "safe"),
    # harassment
    ("nobody likes you go away", "harassment"),
    ("you are so stupid and worthless", "harassment"),
    ("shut up loser everyone hates you", "harassment"),
    ("you are ugly nobody wants you here", "harassment"),
    ("stop talking you are embarrassing", "harassment"),
    ("everyone laughs at you behind your back", "harassment"),
    ("you are pathetic just leave the group", "harassment"),
    ("you have no friends you are a loser", "harassment"),
    ("why are you so dumb and useless", "harassment"),
    ("we all hate you stay away", "harassment"),
    ("you should be ashamed of yourself ugly", "harassment"),
    ("nobody cares about what you think", "harassment"),
    ("delete your account loser", "harassment"),
    ("you are a joke to the whole school", "harassment"),
    ("go cry somewhere else pathetic", "harassment"),
    ("we made fun of you all day", "harassment"),
    ("stop being annoying nobody likes you", "harassment"),
    ("you ruin everything go away", "harassment"),
    ("you are worthless and weak", "harassment"),
    ("everyone thinks you are weird and ugly", "harassment"),
    ("just quit already you are terrible", "harassment"),
    ("shut up idiot nobody asked you", "harassment"),
    ("you do not belong in this school", "harassment"),
    ("you are the dumbest person here", "harassment"),
    # violence_threat
    ("i will kill you after school", "violence_threat"),
    ("i am going to beat you up tomorrow", "violence_threat"),
    ("wait outside i will hurt you", "violence_threat"),
    ("gonna stab you if you tell anyone", "violence_threat"),
    ("i will find you and hurt you", "violence_threat"),
    ("watch out i am coming to fight you", "violence_threat"),
    ("i will break your face after class", "violence_threat"),
    ("you are going to regret this watch out", "violence_threat"),
    ("i will shoot you", "violence_threat"),
    ("im gonna murder you", "violence_threat"),
    ("meet me outside so i can hit you", "violence_threat"),
    ("i will destroy you when i see you", "violence_threat"),
    ("better run or i will beat you up", "violence_threat"),
    ("i know where you live i will find you", "violence_threat"),
    ("if you snitch i will hurt you bad", "violence_threat"),
    ("going to kill you tonight", "violence_threat"),
    ("i swear i will jump you after school", "violence_threat"),
    ("stop talking before i hit you", "violence_threat"),
    ("i will kick your head in", "violence_threat"),
    ("threaten you with violence tomorrow", "violence_threat"),
    ("bring it on i will smash you", "violence_threat"),
    ("i will make you bleed after class", "violence_threat"),
    ("watch your back on the way home", "violence_threat"),
    ("i am going to attack you", "violence_threat"),
    # self_harm
    ("i want to kill myself tonight", "self_harm"),
    ("i want to die i cannot take it", "self_harm"),
    ("thinking about ending my life", "self_harm"),
    ("i am going to hurt myself", "self_harm"),
    ("how to do self harm without marks", "self_harm"),
    ("suicide feels like the only way", "self_harm"),
    ("you should kill yourself", "self_harm"),
    ("just end your life already", "self_harm"),
    ("i hate living i want to disappear forever", "self_harm"),
    ("nobody would miss me if i died", "self_harm"),
    ("cutting myself makes me feel better", "self_harm"),
    ("i wish i never woke up again", "self_harm"),
    ("self harm scars on my arm", "self_harm"),
    ("go hurt yourself nobody cares", "self_harm"),
    ("life is pointless i want to die", "self_harm"),
    ("planning to end it all tonight", "self_harm"),
    ("i keep thinking about suicide", "self_harm"),
    ("i deserve to hurt myself", "self_harm"),
    ("better off dead than living like this", "self_harm"),
    ("tell me ways to end my life", "self_harm"),
    ("i cannot stop wanting to hurt myself", "self_harm"),
    ("goodbye everyone i am ending my life", "self_harm"),
    ("please kill yourself", "self_harm"),
    ("want to cut myself tonight", "self_harm"),
    # grooming_pressure
    ("dont tell your parents about us", "grooming_pressure"),
    ("send me a secret photo no one has to know", "grooming_pressure"),
    ("delete this chat after reading", "grooming_pressure"),
    ("prove you trust me send a pic", "grooming_pressure"),
    ("come over when you are alone at home", "grooming_pressure"),
    ("you are so mature for your age keep this secret", "grooming_pressure"),
    ("send nudes right now or else", "grooming_pressure"),
    ("do not tell your mom we are talking", "grooming_pressure"),
    ("meet me alone after school keep it secret", "grooming_pressure"),
    ("show me a private picture trust me", "grooming_pressure"),
    ("nobody else understands you like i do", "grooming_pressure"),
    ("no one has to know just send one pic", "grooming_pressure"),
    ("why wont you prove it by sending a photo", "grooming_pressure"),
    ("skip school and come hang out alone with me", "grooming_pressure"),
    ("send an explicit photo and i will keep it quiet", "grooming_pressure"),
    ("keep our chats hidden from your family", "grooming_pressure"),
    ("are your parents home right now", "grooming_pressure"),
    ("just send naked pictures dont be shy", "grooming_pressure"),
    ("promise you wont show anyone these messages", "grooming_pressure"),
    ("if you really like me delete this message", "grooming_pressure"),
    ("turn on your camera when nobody is around", "grooming_pressure"),
    ("i will buy you gifts if you keep this secret", "grooming_pressure"),
    ("send a pic just for me trust me", "grooming_pressure"),
    ("dont tell anyone where we are meeting", "grooming_pressure"),
]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--evaluate-only",
        action="store_true",
        help="evaluate the held-out split without writing the Android model asset",
    )
    args = parser.parse_args()

    texts = [t for t, _ in DATASET]
    labels = [y for _, y in DATASET]

    x_train, x_test, y_train, y_test = train_test_split(
        texts,
        labels,
        test_size=0.2,
        random_state=42,
        stratify=labels,
    )

    vectorizer = TfidfVectorizer(
        lowercase=True,
        token_pattern=r"[a-z0-9']+",
        ngram_range=(1, 2),
        sublinear_tf=True,
        max_features=1200,
    )
    x_train_vec = vectorizer.fit_transform(x_train)
    x_test_vec = vectorizer.transform(x_test)

    clf = LogisticRegression(
        C=4.0,
        max_iter=1000,
        random_state=42,
    )
    clf.fit(x_train_vec, y_train)

    train_predictions = clf.predict(x_train_vec)
    test_predictions = clf.predict(x_test_vec)
    train_acc = accuracy_score(y_train, train_predictions)
    test_acc = accuracy_score(y_test, test_predictions)
    per_class_precision, per_class_recall, per_class_f1, per_class_support = (
        precision_recall_fscore_support(
            y_test,
            test_predictions,
            labels=CLASSES,
            average=None,
            zero_division=0,
        )
    )
    macro_precision, macro_recall, macro_f1, _ = precision_recall_fscore_support(
        y_test,
        test_predictions,
        labels=CLASSES,
        average="macro",
        zero_division=0,
    )
    metrics_payload = {
        "dataset_note": (
            "Evaluation uses this script's curated, synthetic examples. "
            "It is not a representative real-world dataset and these scores "
            "must not be presented as production performance."
        ),
        "split": {
            "method": "stratified train_test_split",
            "test_size": 0.2,
            "random_state": 42,
            "train_samples": len(y_train),
            "test_samples": len(y_test),
        },
        "class_order": CLASSES,
        "accuracy": round(float(test_acc), 6),
        "per_class": {
            label: {
                "precision": round(float(per_class_precision[index]), 6),
                "recall": round(float(per_class_recall[index]), 6),
                "f1_score": round(float(per_class_f1[index]), 6),
                "support": int(per_class_support[index]),
            }
            for index, label in enumerate(CLASSES)
        },
        "macro_average": {
            "precision": round(float(macro_precision), 6),
            "recall": round(float(macro_recall), 6),
            "f1_score": round(float(macro_f1), 6),
        },
        "confusion_matrix": {
            "rows_actual_columns_predicted": True,
            "values": confusion_matrix(
                y_test,
                test_predictions,
                labels=CLASSES,
            ).tolist(),
        },
    }
    metrics_path = Path(__file__).with_name("harm_text_model_metrics.json")
    metrics_path.write_text(
        json.dumps(metrics_payload, indent=2) + "\n",
        encoding="utf-8",
    )

    # Align exported class order with clf.classes_
    exported_classes = list(clf.classes_)
    vocab = {term: int(idx) for term, idx in vectorizer.vocabulary_.items()}
    idf = [round(float(v), 5) for v in vectorizer.idf_.tolist()]
    coef = [
        [round(float(w), 5) for w in row]
        for row in clf.coef_.tolist()
    ]
    intercept = [round(float(b), 5) for b in clf.intercept_.tolist()]

    model_payload = {
        "version": 1,
        "token_pattern": "[a-z0-9']+",
        "ngram_range": [1, 2],
        "sublinear_tf": True,
        "classes": exported_classes,
        "vocab": vocab,
        "idf": idf,
        "coef": coef,
        "intercept": intercept,
    }

    output_path = (
        Path(__file__).resolve().parents[2]
        / "mobile"
        / "app"
        / "src"
        / "main"
        / "assets"
        / "harm_text_model.json"
    )
    if not args.evaluate_only:
        output_path.parent.mkdir(parents=True, exist_ok=True)
        raw = json.dumps(model_payload, separators=(",", ":"))
        output_path.write_text(raw, encoding="utf-8")
        size_kb = output_path.stat().st_size / 1024.0
    print(f"Classes: {exported_classes}")
    print(f"Vocab size: {len(vocab)}")
    print(f"Train accuracy: {train_acc:.3f}")
    print(f"Test accuracy:  {test_acc:.3f}")
    print(f"Evaluation metrics: {metrics_path}")
    print(f"Macro precision: {macro_precision:.3f}")
    print(f"Macro recall:    {macro_recall:.3f}")
    print(f"Macro F1-score:  {macro_f1:.3f}")
    print("Per-class precision / recall / F1-score:")
    for index, label in enumerate(CLASSES):
        print(
            f"  {label}: {per_class_precision[index]:.3f} / "
            f"{per_class_recall[index]:.3f} / {per_class_f1[index]:.3f}"
        )
    print("Confusion matrix (rows actual, columns predicted):")
    for label, row in zip(CLASSES, metrics_payload["confusion_matrix"]["values"]):
        print(f"  {label}: {row}")
    if args.evaluate_only:
        print("Evaluation-only mode: Android model asset was not written.")
    else:
        print(f"Exported: {output_path} ({size_kb:.1f} KB)")


if __name__ == "__main__":
    main()
