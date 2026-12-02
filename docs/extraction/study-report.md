# Study texts: build report

Source: Bíblia Interlinear, gh-pages commit `2f53eafc80a98f1f3dab0e7d838f93ad451c5ff0`.

Regenerate with `tools/study-data/build_study.py <checkout> <repo>`.

## study-hebrew-bible

- 39 books, 929 chapters, 23208 blocks (63 psalm titles), 305516 original words
- 1 blocks with no counterpart in the original text
- Gloss kinds: aligned 257233, most common rendering 36561, by rule 11722

## study-greek-nt

- 27 books, 260 chapters, 7958 blocks (0 psalm titles), 137607 original words
- 27 blocks with no counterpart in the original text
- Gloss kinds: aligned 108601, most common rendering 20877, by rule 8129

## Lexicon

- 14204 entries; words without a Strong's key: none
- Entries whose origin, definition or renderings may still hold Portuguese: 0

## BSB New Testament cross-check

Against the built-in `bsb-new-testament.json` (extracted from the print PDF): 7596 verses identical, 345 different, 17 absent there.

First differences:

```
Matthew 1:24
  study:    When Joseph woke up, he did as the angel of the Lord had commanded him, and embraced Mary as his wife.
  built-in: When Joseph woke up, he did as the angel of the Lord had commanded him and embraced Mary as his wife.
Matthew 2:18
  study:    “A voice is heard in Ramah, weeping and great mourning, Rachel weeping for her children, and refusing to be comforted, because they are no more.”
  built-in: “A voice is heard in Ramah, weeping and great mourning, Rachel weeping for her children and refusing to be comforted, because they are no more.”
Matthew 3:3
  study:    This is he who was spoken of through the prophet Isaiah: “A voice of one calling in the wilderness, ‘Prepare the way for the Lord, make straight paths for Him.’”
  built-in: This is he who was spoken of through the prophet Isaiah: “A voice of one calling in the wilderness, ‘Prepare the way for the Lord, make straight paths for Him.’ ”
Matthew 4:10
  study:    “Away from Me, Satan!” Jesus declared. “For it is written: ‘Worship the Lord your God and serve Him only.’”
  built-in: “Away from Me, Satan!” Jesus told him. “For it is written: ‘Worship the Lord your God and serve Him only.’”
Matthew 4:24
  study:    News about Him spread all over Syria, and people brought to Him all who were ill with various diseases, those suffering acute pain, the demon-possessed, those having seizures, and the paralyzed—and He healed them.
  built-in: News about Him spread all over Syria, and people brought to Him all who were ill with various diseases, those suffering acute pain, the demon-possessed, those having seizures, and the paralyzed, and He healed them.
Matthew 4:25
  study:    The large crowds that followed Him came from Galilee, the Decapolis, Jerusalem, Judea, and beyond the Jordan.
  built-in: Large crowds followed Him, having come from Galilee, the Decapolis, Jerusalem, Judea, and beyond the Jordan.
Matthew 5:12
  study:    Rejoice and be glad, because great is your reward in heaven; for in the same way they persecuted the prophets before you.
  built-in: Rejoice and be glad, because great is your reward in heaven, for in the same way they persecuted the prophets before you.
Matthew 6:26
  study:    Look at the birds of the air: They do not sow or reap or gather into barns—and yet your heavenly Father feeds them. Are you not much more valuable than they?
  built-in: Look at the birds of the air: They do not sow or reap or gather into barns, and yet your heavenly Father feeds them. Are you not much more valuable than they?
Matthew 7:2
  study:    For with the same judgment you pronounce, you will be judged; and with the measure you use, it will be measured to you.
  built-in: For with the same judgment you pronounce, you will be judged, and with the measure you use, it will be measured to you.
Matthew 7:3
  study:    Why do you look at the speck in your brother’s eye, but fail to notice the beam in your own eye?
  built-in: Why do you look at the speck in your brother’s eye but fail to notice the beam in your own eye?
Matthew 8:9
  study:    For I myself am a man under authority, with soldiers under me. I tell one to go, and he goes; and another to come, and he comes. I tell my servant to do something, and he does it.”
  built-in: For I myself am a man under authority, with soldiers under me. I tell one to go, and he goes, and another to come, and he comes. I tell my servant to do something, and he does it.”
Matthew 8:17
  study:    This was to fulfill what was spoken through the prophet Isaiah: “He took on our infirmities and carried our diseases.”
  built-in: This was to fulfill what was spoken through the prophet Isaiah: “He took up our infirmities and carried our diseases.”
Matthew 8:24
  study:    Suddenly a violent storm came up on the sea, so that the boat was engulfed by the waves; but Jesus was sleeping.
  built-in: Suddenly a violent storm came up on the sea, so that the boat was engulfed by the waves. But Jesus was sleeping.
Matthew 9:5
  study:    Which is easier: to say, ‘Your sins are forgiven,’ or to say, ‘Get up and walk?’
  built-in: Which is easier: to say, ‘Your sins are forgiven,’ or to say, ‘Get up and walk’?
Matthew 9:6
  study:    But so that you may know that the Son of Man has authority on earth to forgive sins...” Then He said to the paralytic, “Get up, pick up your mat, and go home.”
  built-in: But so that you may know that the Son of Man has authority on earth to forgive sins. . . ” Then He said to the paralytic, “Get up, pick up your mat, and go home.”
Matthew 9:14
  study:    At that time John’s disciples came to Jesus and asked, “Why is it that we and the Pharisees fast so often, but Your disciples do not fast?”
  built-in: Then John’s disciples came to Jesus and asked, “Why is it that we and the Pharisees fast so often, but Your disciples do not fast?”
Matthew 9:22
  study:    Jesus turned and saw her. “Take courage, daughter,” He said, “your faith has healed you.” And the woman was cured from that very hour.
  built-in: Jesus turned and saw her. “Take courage, daughter,” He said, “your faith has healed you.” And the woman was healed from that very hour.
Matthew 10:9
  study:    Do not carry any gold or silver or copper in your belts.
  built-in: Do not take along any gold or silver or copper in your belts.
Matthew 10:13
  study:    If the home is worthy, let your peace rest on it; but if it is not, let your peace return to you.
  built-in: If the home is worthy, let your peace rest on it, but if it is not, let your peace return to you.
Matthew 10:17
  study:    But beware of men; for they will hand you over to their councils and flog you in their synagogues.
  built-in: But beware of men, for they will hand you over to their councils and flog you in their synagogues.
Matthew 10:18
  study:    On My account, you will be brought before governors and kings as witnesses to them and to the Gentiles.
  built-in: On My account you will be brought before governors and kings as witnesses to them and to the Gentiles.
Matthew 11:29
  study:    Take My yoke upon you and learn from Me; for I am gentle and humble in heart, and you will find rest for your souls.
  built-in: Take My yoke upon you and learn from Me, for I am gentle and humble in heart, and you will find rest for your souls.
Matthew 12:6
  study:    But I tell you that something greater than the temple is here.
  built-in: But I tell you that One greater than the temple is here.
Matthew 12:33
  study:    Make a tree good and its fruit will be good, or make a tree bad and its fruit will be bad; for a tree is known by its fruit.
  built-in: Make a tree good and its fruit will be good, or make a tree bad and its fruit will be bad, for a tree is known by its fruit.
Matthew 12:34
  study:    You brood of vipers, how can you who are evil say anything good? For out of the overflow of the heart, the mouth speaks.
  built-in: You brood of vipers, how can you who are evil say anything good? For out of the overflow of the heart the mouth speaks.
Matthew 12:45
  study:    Then it goes and brings with it seven other spirits more wicked than itself, and they go in and dwell there; and the final plight of that man is worse than the first. So will it be with this wicked generation.”
  built-in: Then it goes and brings with it seven other spirits more wicked than itself, and they go in and dwell there. And the final plight of that man is worse than the first. So will it be with this wicked generation.”
Matthew 13:30
  study:    Let both grow together until the harvest. At that time I will tell the harvesters: First collect the weeds and tie them in bundles to be burned; then gather the wheat into my barn.’”
  built-in: Let both grow together until the harvest. At that time I will tell the harvesters: First collect the weeds and tie them in bundles to be burned; then gather the wheat into my barn.’ ”
Matthew 13:31
  study:    He put before them another parable: “The kingdom of heaven is like a mustard seed that a man planted in his field.
  built-in: He put before them another parable: “The kingdom of heaven is like a mustard seed that a man took and planted in his field.
Matthew 13:49
  study:    So will it be at the end of the age: The angels will come and separate the wicked from the righteous,
  built-in: So will it be at the end of the age: The angels will come and separate the wicked from the righteous
Matthew 14:21
  study:    About five thousand men were fed, in addition to women and children.
  built-in: About five thousand men were fed, besides women and children.
Matthew 14:23
  study:    After He had sent them away, He went up on the mountain by Himself to pray. When evening came, He was there alone,
  built-in: After He had dismissed them, He went up on the mountain by Himself to pray. When evening came, He was there alone,
Matthew 14:30
  study:    But when he saw the strength of the wind, he was afraid, and beginning to sink, cried out, “Lord, save me!”
  built-in: But when he saw the strength of the wind, he was afraid and, beginning to sink, cried out, “Lord, save me!”
Matthew 15:38
  study:    A total of four thousand men were fed, in addition to women and children.
  built-in: A total of four thousand men were fed, besides women and children.
Matthew 17:21 not in the built-in BSB
Matthew 17:26
  study:    “From others,” Peter answered. “Then the sons are exempt,” Jesus declared.
  built-in: “From others,” Peter answered. “Then the sons are exempt,” Jesus said to him.
Matthew 18:11 not in the built-in BSB
Matthew 18:24
  study:    As he began the settlements, a debtor was brought to him owing ten thousand talents.
  built-in: As he began the settlements, a debtor owing ten thousand talents was brought to him.
Matthew 18:32
  study:    Then the master summoned him and declared, ‘You wicked servant! I forgave all your debt because you begged me.
  built-in: Then the master summoned him and said, ‘You wicked servant! I forgave all your debt because you begged me.
Matthew 19:8
  study:    Jesus replied, “Moses permitted you to divorce your wives because of your hardness of heart; but it was not this way from the beginning.
  built-in: Jesus replied, “Moses permitted you to divorce your wives because of your hardness of heart. But it was not this way from the beginning.
Matthew 19:9
  study:    Now I tell you that whoever divorces his wife, except for sexual immorality, and marries another woman, commits adultery.”
  built-in: Now I tell you that whoever divorces his wife, except for sexual immorality, and marries another woman commits adultery.”
Matthew 23:14 not in the built-in BSB
Mark 7:16 not in the built-in BSB
Mark 9:44 not in the built-in BSB
Mark 9:46 not in the built-in BSB
Mark 11:26 not in the built-in BSB
Mark 15:28 not in the built-in BSB
Luke 17:36 not in the built-in BSB
Luke 23:17 not in the built-in BSB
John 5:4 not in the built-in BSB
Acts 8:37 not in the built-in BSB
Acts 15:34 not in the built-in BSB
Acts 24:7 not in the built-in BSB
Acts 28:29 not in the built-in BSB
Romans 16:24 not in the built-in BSB
Revelation 12:18 not in the built-in BSB
```

## Problems

- MAT 17:21: no English text
- MAT 18:11: no English text
- MAT 23:14: no English text
- MRK 7:16: no English text
- MRK 9:44: no English text
- MRK 9:46: no English text
- MRK 11:26: no English text
- MRK 15:28: no English text
- LUK 17:36: no English text
- LUK 23:17: no English text
- JHN 5:4: no English text
- ACT 8:37: no English text
- ACT 15:34: no English text
- ACT 24:7: no English text
- ACT 28:29: no English text
- ROM 16:24: no English text
- REV 12:18: no English text
