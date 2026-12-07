package io.jdbt

import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import io.jdbt.cli.CompileCommand
import io.jdbt.cli.DagCommand
import io.jdbt.cli.JdbtCommand
import io.jdbt.cli.ListMacrosCommand
import io.jdbt.cli.RunCommand
import io.jdbt.cli.TestCommand
import io.jdbt.cli.ValidateCommand

fun main(args: Array<String>) {
    JdbtCommand()
        .subcommands(
            RunCommand(),
            CompileCommand(),
            TestCommand(),
            DagCommand(),
            ValidateCommand(),
            ListMacrosCommand()
        )
        .main(args)
}
