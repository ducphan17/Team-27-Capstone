# SentenceBuilder

SentenceBuilder is a JavaFX desktop app that imports plain-text files and stores
word and word-pair counts in MySQL. It uses those counts to generate sentences
individually or in batches and suggest the next word as you type. You can also
inspect word statistics and review generated sentences.

## Run locally

1. Install a JDK (21 or later), Maven (3.9 or later), Git, and MySQL 8.4. Start
   MySQL locally on port 3306 and make sure the `mysql` command is available.
   On macOS with Homebrew, run `brew install mysql@8.4` and
   `brew services start mysql@8.4`. On Windows, you can start MySQL from Services.

**(!!!DON'T RUN GIT CLONE FROM STEP 2 IF YOU EXTRACTED THE FILES FROM THE ZIP ALREADY!!! Skip to step 3)**

2. Clone the repository and enter the project directory. (!!!DON'T RUN GIT CLONE IF YOU EXTRACTED FROM THE ZIP FILE ALREADY!!!)

   ```sh
   git clone https://github.com/ducphan17/Team-27-Capstone.git
   cd Team-27-Capstone
   ```
   
3. From the project directory, open the MySQL client with `mysql -u root -p`.
   At the `mysql>` prompt, load the schema and create the app user. Replace
   `choose-a-password` with your own password.

   ```sql
   SOURCE src/main/resources/schema.sql

   CREATE USER IF NOT EXISTS 'sentencebuilder'@'localhost'
       IDENTIFIED BY 'choose-a-password';
   GRANT ALL PRIVILEGES ON sentencebuilder.*
       TO 'sentencebuilder'@'localhost';
   EXIT;
   ```

   If the user already exists, use its existing password in the next step.
   If you are upgrading a database whose `word_pair` table lacks
   `last_used`, reconnect as root and run
   `ALTER TABLE sentencebuilder.word_pair ADD COLUMN last_used DATETIME NULL;` once.

4. Copy `db.properties.example` to `db.properties` in the project root. Set
   `db.password` to the MySQL app user's password. The example already points to
   `jdbc:mysql://localhost:3306/sentencebuilder` and uses the `sentencebuilder`
   account.

5. Start the app from the project root.

   ```sh
   mvn clean javafx:run
   ```

   To launch from an IDE, run `edu.sentencebuilder.ui.Launcher` with the project
   root as the working directory. Once the app opens, use the **Import** tab to
   load a text file from `samples/` or your own collection before generating
   sentences.

[Development guide](README-DEVELOPMENT.md)
