package dev.gazon1.pkl

import org.gradle.api.GradleException
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object PklFiles {
    /** The suffix of the backup of a result. */
    const val BACKUP_SUFFIX = ".pkl-backup"

    /**
     * The file operations a publication is made of.
     *
     * The seam exists so that a failure of the PUBLICATION can be proved: a
     * filesystem that fails on demand is not something a test can ask for, and
     * a publication that cannot fail is a publication whose failure nobody
     * proved.
     */
    interface Operations {
        /** Moves [source] onto [target]. */
        fun move(
            source: File,
            target: File,
        )

        /** Removes [target] and everything under it. */
        fun remove(target: File)
    }

    /** The operations of a publication on a real filesystem. */
    object RealOperations : Operations {
        override fun move(
            source: File,
            target: File,
        ) {
            // An atomic move is the whole of the guarantee: if the filesystem
            // cannot move atomically, the publication fails rather than falling
            // back to a move that can leave the result half-written.
            try {
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (error: AtomicMoveNotSupportedException) {
                throw GradleException("Pkl publication requires atomic directory moves; use a local filesystem for $target.", error)
            }
        }

        override fun remove(target: File) {
            if (!target.exists()) {
                return
            }
            if (!target.deleteRecursively()) {
                throw GradleException("${target.path}: the file could not be removed")
            }
        }
    }

    /** A fresh sibling directory, on the same filesystem as the publication target. */
    fun stagingOf(target: File): File {
        Files.createDirectories(target.parentFile.toPath())
        return Files.createTempDirectory(target.parentFile.toPath(), ".pkl-stage-").toFile()
    }

    /** The backup of [target]: next to it, on the same filesystem. */
    fun backupOf(target: File): File = File(target.parentFile, ".${target.name}$BACKUP_SUFFIX")

    /**
     * Publish [staging] as [target], replacing the result that is there.
     *
     * The result that is there is moved aside before the new one is put in
     * its place, and it is moved back when the publication fails. A failure
     * of the publication therefore leaves the result of the build before it
     * exactly as it was.
     */
    fun publish(
        staging: File,
        target: File,
        operations: Operations = RealOperations,
    ) {
        val parent = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw GradleException("${target.path}: the directory of the result could not be created")
        }
        val backup = backupOf(target)
        recover(backup, target, operations)

        val hadResult = target.exists()
        if (hadResult) {
            try {
                operations.move(target, backup)
            } catch (error: Exception) {
                throw GradleException(
                    "${target.path}: the result of the build before it could not be set aside — ${error.message}",
                )
            }
        }
        try {
            operations.move(staging, target)
        } catch (publication: Exception) {
            val restoration = restore(backup, target, hadResult, operations)
            throw GradleException(
                if (restoration == null) {
                    "${target.path}: the new result could not be published — ${publication.message}\n" +
                        "${target.path}: the result of the build before it was restored"
                } else {
                    "${target.path}: the new result could not be published — ${publication.message}\n" +
                        "${target.path}: the result of the build before it could not be restored — " +
                        "${restoration.message}\n" +
                        "${backup.path}: the result of the build before it is still there"
                },
            )
        }
        if (hadResult) {
            try {
                operations.remove(backup)
            } catch (cleanup: Exception) {
                throw GradleException(
                    "${target.path}: the new result was published, but the result of the build before it " +
                        "could not be removed — ${cleanup.message}\n" +
                        "${backup.path}: the result of the build before it is still there",
                )
            }
        }
    }

    /**
     * The leftover of a publication that failed to restore.
     *
     * A backup with no result next to it is the copy of the result of the
     * build before it, and it is put back where it belongs. A backup next to
     * a result is a leftover of an earlier build, and the result next to it
     * is the newer one.
     */
    fun recover(
        backup: File,
        target: File,
        operations: Operations,
    ) {
        if (!backup.exists()) {
            return
        }
        if (!target.exists()) {
            try {
                operations.move(backup, target)
            } catch (error: Exception) {
                throw GradleException(
                    "${backup.path}: the result of a failed publication could not be restored — ${error.message}",
                )
            }
            return
        }
        try {
            operations.remove(backup)
        } catch (error: Exception) {
            throw GradleException(
                "${backup.path}: the leftover of a failed publication could not be removed — ${error.message}",
            )
        }
    }

    /**
     * The result of the build before it, put back where it belongs.
     *
     * The failure of the restoration is returned and not thrown: it belongs
     * to the report of the publication, and the two of them are told
     * together.
     */
    private fun restore(
        backup: File,
        target: File,
        hadResult: Boolean,
        operations: Operations,
    ): Exception? {
        if (!hadResult) {
            return null
        }
        return try {
            operations.move(backup, target)
            null
        } catch (error: Exception) {
            error
        }
    }
}
