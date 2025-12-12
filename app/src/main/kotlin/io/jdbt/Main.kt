package io.jdbt

import com.github.ajalt.clikt.core.subcommands
import io.jdbt.cli.CompileCommand
import io.jdbt.cli.JdbtCommand
import io.jdbt.cli.ListMacrosCommand
import io.jdbt.cli.MigrateCommand
import io.jdbt.cli.RunCommand
import io.jdbt.cli.TestCommand

fun main(args: Array<String>) {
    JdbtCommand()
            .subcommands(
                    RunCommand(),
                    CompileCommand(),
                    TestCommand(),
                    MigrateCommand(),
                    ListMacrosCommand()
            )
            .main(args)
}
